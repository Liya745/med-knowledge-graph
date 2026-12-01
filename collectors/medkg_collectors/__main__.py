"""运行一份 medkg 采集契约 v1 任务。"""
import argparse
import base64
import json
import sys
from datetime import datetime, timezone
from functools import lru_cache
from urllib.parse import urlsplit

from .common.assets import validate
from .common.transport import Client, ERRORS, check_url
from .sources import cblue, fujian, futian, nhc, opencmkg, taiwan, who, wikidata, zhwiki
from .sources.china_cdc.collector import collect as collect_cdc

SOURCES = {source.__name__.rsplit(".", 1)[1]: source for source in
           (who, nhc, futian, fujian, wikidata, zhwiki, opencmkg, cblue, taiwan)}


def prepare(task):
    if not isinstance(task, dict) or type(task.get("contract_version")) is not int or task["contract_version"] != 1:
        raise ValueError("需要 v1 任务对象")
    code = task.get("collector_code")
    if not isinstance(code, str) or code not in SOURCES:
        raise ValueError("未知的 collector_code")
    source = SOURCES[code]
    for key in ("batch_id", "entry_id"):
        if type(task.get(key)) is not int or task[key] < 1:
            raise ValueError(f"{key} 必须为正整数")
    entry = task.get("entry_url")
    if not isinstance(entry, str) or check_url(entry, source.HOSTS).query:
        raise ValueError("需要无查询参数的来源入口 URL")
    options = task.get("options", {})
    if not isinstance(options, dict) or options.keys() - ({"max_items"} | getattr(source, "OPTIONS", set())):
        raise ValueError("来源不支持所给选项")
    limit = options.get("max_items")
    if "max_items" in options and (type(limit) is not int or limit < 1):
        raise ValueError("max_items 必须为正整数")
    client = Client(source.HOSTS)
    return source, client, source.plan(entry, options, client), limit


def collect(task, emit):
    if isinstance(task, dict) and task.get("collector_code") == "china_cdc_health":
        return collect_cdc(task, emit)
    batch = task.get("batch_id") if isinstance(task, dict) else None
    fetched = failed = 0
    seen = set()
    limit_reached = False
    error = None
    try:
        source, client, plan, limit = prepare(task)
        get_package = lru_cache(maxsize=1)(client.get)
    except ERRORS as exc:
        error = str(exc)
    while error is None:
        try:
            asset = next(plan)
            check_url(asset.url, source.HOSTS)
        except StopIteration:
            break
        except ERRORS as exc:
            error = str(exc)
            break
        key = (asset.url, tuple(sorted(asset.params.items())))
        if key in seen:
            continue
        seen.add(key)
        event = dict(batch_id=batch, origin_url=asset.url, request_method="GET", request_params=asset.params)
        body = None
        try:
            response = (source.read_member(asset, get_package) if source is cblue else client.get(asset.url))
            validate(asset, response)
            name = response.filename or asset.filename or urlsplit(asset.url).path.rsplit("/", 1)[-1]
            event.update(event="item", title=asset.title or name, original_name=name, raw_format=asset.fmt,
                         fetched_at=datetime.now(timezone.utc).isoformat())
            if response.content_type:
                event["content_type"] = response.content_type
            if asset.records is not None:
                event["record_count"] = asset.records
            if asset.flagged_records:
                event["quality_warning"] = dict(flagged_records=asset.flagged_records,
                                                example_records=asset.flagged_examples)
            body = response.data
            fetched += 1
        except ERRORS as exc:
            event.update(event="item_error", error=str(exc))
            failed += 1
        emit(event, body)
        if len(seen) == limit:
            limit_reached = True
            break
    emit(dict(event="finished", batch_id=batch, traversal_completed=error is None,
              limit_reached=limit_reached, fetched=fetched, failed=failed, error=error), None)
    return int(error is not None or failed > 0)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--preview", action="store_true", help="真实下载并验证，仅输出元数据")
    args = parser.parse_args()
    try:
        task = json.load(sys.stdin.buffer)
    except ValueError as exc:
        parser.exit(2, f"Invalid task JSON: {exc}\n")
    sys.stdout.reconfigure(encoding="utf-8")

    def emit(event, body):
        if body is not None:
            event["byte_length"] = len(body)
            if args.preview:
                event["event"] = "preview"
            else:
                event["content_base64"] = base64.b64encode(body).decode("ascii")
        print(json.dumps(event, ensure_ascii=False), flush=True)

    return collect(task, emit)


if __name__ == "__main__":
    sys.exit(main())
