"""中国疾控中心慢性非传染性疾病栏目原始 HTML 采集。"""

import http.client
import re
import time
from collections import deque
from datetime import datetime, timezone
from html.parser import HTMLParser
from urllib.parse import urljoin
from urllib.request import HTTPRedirectHandler, Request, build_opener


CODE = "china_cdc_health"
BASE = "https://www.chinacdc.cn/jkkp/mxfcrb/"
COLUMNS = tuple(BASE + code + "/" for code in ("fpdx", "xxg", "zlaz"))
ARTICLE = re.compile(r"\d{6}/t\d{8}_\d+\.html?")
PAGE = re.compile(r"index_\d+\.html")
MAX_BYTES = 8 * 1024 * 1024
FETCH_ERRORS = (OSError, http.client.HTTPException, ValueError, LookupError)


class PageParser(HTMLParser):
    """只在栏目文章列表里发现原件；详情页使用 h5 正标题。"""

    def __init__(self, url):
        super().__init__()
        self.url = url
        self.column = urljoin(url, "./")
        self.body_depth = 0
        self.hidden = False
        self.has_content = False
        self.list_found = False
        self.list_depth = 0
        self.item_matched = False
        self.unrecognized_item = False
        self.articles = {}
        self.pages = {}
        self.in_heading = False
        self.heading = []

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag == "div" and (self.body_depth or attrs.get("id") == "articleCon"):
            self.body_depth += 1
        if self.body_depth and tag in ("style", "script"):
            self.hidden = True
        if self.body_depth and tag in ("img", "video", "source") and attrs.get("src"):
            self.has_content = True
        if tag == "ul":
            if self.list_depth or "xw_list" in (attrs.get("class") or "").split():
                self.list_depth += 1
                self.list_found = True
        if tag == "li" and self.list_depth:
            self.item_matched = False
        if tag == "h5" and not self.heading:
            self.in_heading = True
        if tag == "a" and attrs.get("href"):
            url = urljoin(self.url, attrs["href"]).split("#", 1)[0]
            path = url.removeprefix(self.column)
            if self.list_depth and ARTICLE.fullmatch(path):
                self.articles[url] = None
                self.item_matched = True
            if PAGE.fullmatch(path):
                self.pages[url] = None

    def handle_endtag(self, tag):
        if tag == "div" and self.body_depth:
            self.body_depth -= 1
        if tag in ("script", "style"):
            self.hidden = False
        if tag == "li" and self.list_depth and not self.item_matched:
            self.unrecognized_item = True
        if tag == "ul" and self.list_depth:
            self.list_depth -= 1
        if tag == "h5":
            self.in_heading = False

    def handle_data(self, data):
        if self.body_depth and not self.hidden and data.strip():
            self.has_content = True
        if self.in_heading:
            self.heading.append(data)


class NoRedirect(HTTPRedirectHandler):
    # 重定向到其他页面时交回错误，避免将登录页或站外页面当作原件。
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def fetch(url):
    request = Request(url, headers={"User-Agent": "medkg-collector/1.0", "Accept": "text/html"})
    with build_opener(NoRedirect()).open(request, timeout=20) as response:
        if response.status != 200 or response.headers.get_content_type() != "text/html":
            raise ValueError(f"预期完整 HTML，实际为 HTTP {response.status} / {response.headers.get_content_type()}")
        body = response.read(MAX_BYTES + 1)
        if len(body) > MAX_BYTES:
            raise ValueError("单页超过 8 MiB")
        length = response.headers.get("Content-Length")
        if length and len(body) != int(length):
            raise ValueError("响应字节数与 Content-Length 不一致")
        parser = PageParser(url)
        parser.feed(body.decode(response.headers.get_content_charset() or "utf-8-sig"))
        parser.close()
        return parser, body, response.headers["Content-Type"]


def validate_task(task):
    if not isinstance(task, dict):
        raise ValueError("任务必须是 JSON 对象")
    if type(task.get("contract_version")) is not int or task["contract_version"] != 1:
        raise ValueError("仅支持 contract_version 1")
    entry = task.get("entry_url")
    if task.get("collector_code") != CODE or not isinstance(entry, str) or entry.removesuffix("index.html") not in COLUMNS:
        raise ValueError("采集器标识或栏目入口不匹配")
    for name in ("entry_id", "batch_id"):
        if type(task.get(name)) is not int or task[name] < 1:
            raise ValueError(f"{name} 必须为正整数")
    options = task.get("options", {})
    if not isinstance(options, dict) or options.keys() - {"max_items"}:
        raise ValueError("options 仅支持 max_items")
    limit = options.get("max_items")
    if "max_items" in options and (type(limit) is not int or limit < 1):
        raise ValueError("max_items 必须为正整数")
    return limit


def collect(task, emit):
    """emit(event, bytes_or_none) 同步交付；交付通道异常须向调用方传播。"""
    batch = task.get("batch_id") if isinstance(task, dict) else None
    fetched = failed = 0
    reason = None
    limit = None
    try:
        limit = validate_task(task)
    except ValueError as exc:
        reason = str(exc)

    pages = deque()
    if reason is None:
        pages.append(urljoin(task["entry_url"], "index.html"))
    seen_pages = set(pages)
    seen_articles = set()
    while pages and reason is None:
        url = pages.popleft()
        try:
            listing, _, _ = fetch(url)
            if not listing.list_found or listing.unrecognized_item:
                raise ValueError("未识别栏目文章列表或文章链接")
        except FETCH_ERRORS as exc:
            reason = f"栏目遍历失败 {url}：{exc}"
            break
        for article in listing.articles:
            if article in seen_articles:
                continue
            seen_articles.add(article)
            event = dict(batch_id=batch, origin_url=article, request_method="GET", request_params={})
            body = None
            time.sleep(1)
            try:
                page, raw, content_type = fetch(article)
                title = "".join(page.heading).strip()
                if not title or not page.has_content:
                    raise ValueError("未识别文章正标题或正文内容")
                body = raw
                event.update(event="item", title=title, raw_format="HTML", content_type=content_type,
                             fetched_at=datetime.now(timezone.utc).isoformat())
                fetched += 1
            except FETCH_ERRORS as exc:
                event.update(event="item_error", error=str(exc))
                failed += 1
            emit(event, body)
            if len(seen_articles) == limit:
                break
        if len(seen_articles) == limit:
            break
        for link in listing.pages:
            if link not in seen_pages:
                pages.append(link)
                seen_pages.add(link)
        if pages:
            time.sleep(1)

    emit(dict(event="finished", batch_id=batch, traversal_completed=reason is None,
              limit_reached=limit is not None and len(seen_articles) == limit,
              fetched=fetched, failed=failed, error=reason), None)
    return 0 if reason is None and failed == 0 else 1
