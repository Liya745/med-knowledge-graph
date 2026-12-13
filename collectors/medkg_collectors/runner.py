"""启动单个来源，持续输出采集事件。"""
import argparse
import base64
import json
import os
import sys
from datetime import datetime, timezone
from functools import lru_cache
from hashlib import sha256
from pathlib import Path, PurePosixPath
from urllib.parse import unquote, urlsplit
from uuid import uuid4

from .common.assets import DiscoveryError, validate
from .common.transport import Client, ERRORS, check_url
from .registry import module_code


def utc_now():
    return datetime.now(timezone.utc).isoformat()


def collect(code, source, emit, batch_id=None):
    """已注册的来源定义范围。每个范围失败后继续处理其他范围。"""
    run = {"collector_code": code, "run_id": uuid4().hex, "batch_id": batch_id}
    fetched = failed = discovered = completed = discovery_failed = 0
    seen = set()
    emit(dict(run, event="started", started_at=utc_now()), None)
    client = Client(source.HOSTS)
    get_package = lru_cache(maxsize=1)(client.get)
    scopes = iter(source.scopes(client) if hasattr(source, "scopes") else source.SCOPES)

    def report_error(url, stage, error, category=None, params=None):
        event = dict(run, event="item_error", origin_url=url, stage=stage, category=category, error=str(error))
        if stage == "download_or_validation":
            event.update(request_method="GET", request_params=params or {})
        emit(event, None)

    while True:
        try:
            scope = next(scopes)
        except StopIteration:
            break
        except ERRORS as exc:
            report_error(None, "discovery", exc)
            discovery_failed += 1
            break
        if isinstance(scope, DiscoveryError):
            report_error(scope.url, scope.stage, scope.reason)
            discovery_failed += 1
            continue
        category, entry = scope
        discovered += 1
        scope_complete = True
        items = iter(source.plan(entry, client))
        while True:
            try:
                asset = next(items)
            except StopIteration:
                break
            except ERRORS as exc:
                report_error(entry, "discovery", exc, category)
                discovery_failed += 1
                scope_complete = False
                break
            else:
                if isinstance(asset, DiscoveryError):
                    if asset.stage == "discovery":
                        scope_complete = False
                    key = (asset.url, asset.stage)
                    if key in seen:
                        continue
                    seen.add(key)
                    report_error(asset.url, asset.stage, asset.reason, category)
                    if asset.stage == "discovery":
                        discovery_failed += 1
                    else:
                        failed += 1
                    continue
                key = (asset.url, json.dumps(asset.params, sort_keys=True))
                if key in seen:
                    continue
                seen.add(key)
                event = dict(run, event="item", category=asset.category or category,
                             origin_url=asset.url, request_method="GET", request_params=asset.params)
                try:
                    check_url(asset.url, source.HOSTS)
                    response = (source.read_member(asset, get_package) if asset.params.get("member")
                                else asset.response if asset.response is not None else client.get(asset.url))
                    validate(asset, response)
                except ERRORS as exc:
                    report_error(asset.url, "download_or_validation", exc, event["category"], asset.params)
                    failed += 1
                    continue
                filename = response.filename or asset.filename or unquote(PurePosixPath(urlsplit(asset.url).path).name)
                event.update(title=asset.title or filename, raw_format=asset.fmt, fetched_at=utc_now(),
                             byte_length=len(response.data), content_sha256=sha256(response.data).hexdigest())
                if filename:
                    event["original_name"] = filename
                if response.content_type:
                    event["content_type"] = response.content_type
                if asset.parent_url:
                    event["parent_origin_url"] = asset.parent_url
                if asset.records is not None:
                    event["record_count"] = asset.records
                if asset.flagged_records:
                    event["quality_warning"] = {"flagged_records": asset.flagged_records,
                                                "example_records": asset.flagged_examples}
                emit(event, response.data)
                fetched += 1
        completed += int(scope_complete)
    emit(dict(run, event="finished", finished_at=utc_now(), scopes_discovered=discovered,
              scopes_completed=completed, traversal_completed=bool(discovered) and not discovery_failed,
              fetched=fetched, failed=failed + discovery_failed, item_failures=failed,
              discovery_failures=discovery_failed), None)
    return int(not discovered or failed > 0 or discovery_failed > 0)


def main(source, argv=None):
    parser = argparse.ArgumentParser(description="按来源自动采集公开资料。")
    parser.parse_args(argv)
    code = module_code(Path(source.__file__).resolve().parent)
    batch_id = os.environ.get("MEDKG_BATCH_ID")
    if batch_id is not None:
        if not batch_id.isascii() or not batch_id.isdecimal() or len(batch_id) > 20 or int(batch_id) < 1:
            parser.error("MEDKG_BATCH_ID 必须为正整数")
        batch_id = int(batch_id)
    sys.stdout.reconfigure(encoding="utf-8")

    def emit(event, body):
        if body is not None:
            event["content_base64"] = base64.b64encode(body).decode("ascii")
        print(json.dumps(event, ensure_ascii=False), flush=True)

    return collect(code, source, emit, batch_id)
