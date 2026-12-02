"""自动遍历中国疾控中心公开医学科普导航和原件。"""
import re
from collections import deque
from html import unescape
from html.parser import HTMLParser
from pathlib import PurePosixPath
from urllib.parse import urljoin, urlsplit

from medkg_collectors.common.assets import Asset, DiscoveryError
from medkg_collectors.common.transport import ERRORS, Links

HOSTS = {"www.chinacdc.cn"}
HOME = "https://www.chinacdc.cn/"
ROOT = HOME + "jkkp/"
COLUMN = re.compile(r"/jkkp/(?:[a-z0-9_-]+/)*(?:index(?:_\d+)?\.html?)?", re.I)
ARTICLE = re.compile(r"(?:^|/)t\d{8}_\d+\.html?$", re.I)
EDUCATION = re.compile(r"科普|健康[防提指]|防护提示|预防.{0,8}(?:知识|指南|提示)")
EXCLUDE = re.compile(r"采购|招聘|招标|征集|获奖|评审")
MEDIA = {"jpg": "JPEG", "jpeg": "JPEG", "png": "PNG", "gif": "GIF", "webp": "WEBP",
         "mp4": "MP4", "mp3": "MP3", "pdf": "PDF", "docx": "DOCX", "xlsx": "XLSX", "ods": "ODS"}


def absolute(base, href):
    url = urljoin(base, unescape(href.strip())).split("#", 1)[0]
    parts = urlsplit(url)
    if parts.scheme == "https" and parts.netloc in HOSTS and not parts.query:
        return url
    return ""


def index_url(url):
    return url + "index.html" if url.endswith("/") else url


class Page(HTMLParser):
    def __init__(self, response):
        super().__init__()
        self.url = response.url
        self.navigation = {}
        self.assets = {}
        self.title = []
        self.in_title = False
        self.content_depth = 0
        self.attachment_depth = 0
        self.hidden = False
        self.has_content = False
        self.feed(response.data.decode("utf-8-sig"))
        self.close()

    def add_link(self, href, name=""):
        url = absolute(self.url, href)
        if url:
            self.navigation.setdefault(url, name)

    def add_asset(self, href):
        url = absolute(self.url, href)
        suffix = PurePosixPath(urlsplit(url).path).suffix.lower().lstrip(".")
        if url and suffix in MEDIA:
            self.assets.setdefault(url, MEDIA[suffix])
            self.has_content = True

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag in ("script", "style"):
            self.hidden = True
        if tag == "div":
            if self.content_depth or attrs.get("id") == "articleCon":
                self.content_depth += 1
            classes = (attrs.get("class") or "").lower().split()
            if self.attachment_depth or any("attach" in c or c in ("fj", "fjbox") for c in classes):
                self.attachment_depth += 1
        if tag in ("h1", "h5") and not self.title:
            self.in_title = True
        if tag == "a" and attrs.get("href"):
            self.add_link(attrs["href"], attrs.get("title") or "")
            if self.content_depth or self.attachment_depth:
                self.add_asset(attrs["href"])
        if self.content_depth and tag in ("img", "video", "source", "audio"):
            for key in ("src", "data-src", "poster"):
                if attrs.get(key):
                    self.add_asset(attrs[key])

    def handle_endtag(self, tag):
        if tag == "div":
            self.content_depth = max(0, self.content_depth - 1)
            self.attachment_depth = max(0, self.attachment_depth - 1)
        if tag in ("script", "style"):
            self.hidden = False
        if tag in ("h1", "h5"):
            self.in_title = False

    def handle_data(self, text):
        if self.hidden:
            if "document.write" in text or "location.replace" in text:
                pattern = r"""(?:href\s*=|location\.replace\(\s*)["']([^"']+)["']"""
                for href in re.findall(pattern, text):
                    self.add_link(href)
            return
        if self.content_depth and text.strip():
            self.has_content = True
        if self.in_title:
            self.title.append(text)


def scopes(client):
    # 首页为科普栏目入口，也可能直接推荐分发在其他栏目的科普文章。
    yield "官网公开科普推荐", HOME
    try:
        links = Links(client.get(ROOT + "index.html")).links
        children = {index_url(url): name for href, name in links
                    if name and (url := absolute(ROOT, href)) and
                    re.fullmatch(r"/jkkp/[^/]+/", urlsplit(url).path)}
        if not children:
            raise ValueError("健康科普首页未识别到一级栏目")
        yield "健康科普首页", ROOT + "index.html"
        for url, name in children.items():
            yield name, url
    except ERRORS as exc:
        yield DiscoveryError(ROOT, str(exc))


def article_assets(url, client, label=""):
    try:
        response = client.get(url)
        page = Page(response)
        title = "".join(page.title).strip()
        if not title or not page.has_content:
            raise ValueError("未识别文章标题或正文")
    except ERRORS as exc:
        yield DiscoveryError(url, str(exc), stage="download_or_validation")
        return
    yield Asset(url, "HTML", title=title, response=response)
    for file_url, fmt in page.assets.items():
        yield Asset(file_url, fmt, title=title + " · " + PurePosixPath(urlsplit(file_url).path).name,
                    parent_url=url)


def plan(entry, client):
    if entry == HOME:
        urls = (url for url, title in Links(client.get(entry)).links
                if absolute(entry, url) and ARTICLE.search(urlsplit(url).path)
                and not url.startswith(ROOT) and EDUCATION.search(title) and not EXCLUDE.search(title))
        for url in dict.fromkeys(urls):
            yield from article_assets(url, client)
        return

    prefix = urljoin(entry, "./")
    queue = deque([entry])
    scanned = {entry}
    articles = set()
    while queue:
        listing = queue.popleft()
        try:
            response = client.get(listing)
            page = Page(response)
        except ERRORS as exc:
            yield DiscoveryError(listing, str(exc))
            continue
        recognized = False
        for url in page.navigation:
            path = urlsplit(url).path
            if not url.startswith(prefix):
                continue
            if ARTICLE.search(path):
                recognized = True
                if url not in articles:
                    articles.add(url)
                    yield from article_assets(url, client)
            elif COLUMN.fullmatch(path):
                target = index_url(url)
                if prefix == ROOT and urljoin(target, "./") != prefix:
                    recognized = True
                    continue
                if target != listing:
                    recognized = True
                if target not in scanned:
                    scanned.add(target)
                    queue.append(target)
        if not recognized and "xw_list" not in response.data.decode("utf-8-sig"):
            yield DiscoveryError(listing, "未识别文章列表或子栏目")
