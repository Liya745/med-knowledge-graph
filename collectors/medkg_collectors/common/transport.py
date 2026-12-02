"""受来源域名约束的 HTTPS 下载和静态页面链接发现。"""
import http.client
import csv
import re
import ssl
import time
from dataclasses import dataclass
from html.parser import HTMLParser
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qsl, urljoin, urlsplit
from urllib.request import HTTPRedirectHandler, HTTPSHandler, Request, build_opener
from zipfile import BadZipFile
from xml.etree.ElementTree import ParseError

MAX_BYTES = 64 * 1024 * 1024
ERRORS = (OSError, ValueError, http.client.HTTPException, BadZipFile, ParseError, LookupError, csv.Error)


def check_url(url, hosts):
    parts = urlsplit(url)
    if parts.scheme != "https" or parts.netloc not in hosts or parts.fragment:
        raise ValueError("地址超出本来源允许的 HTTPS 范围")
    for key, _ in parse_qsl(parts.query):
        if re.search(r"token|secret|credential|signature|password|api.?key", key, re.I):
            raise ValueError("原始地址不能含访问凭据")
    return parts


class Redirect(HTTPRedirectHandler):
    def __init__(self, hosts):
        self.hosts = hosts

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        check_url(newurl, self.hosts)
        return super().redirect_request(req, fp, code, msg, headers, newurl)


@dataclass
class Response:
    data: bytes
    content_type: str
    url: str
    filename: str | None = None


class Client:
    def __init__(self, hosts):
        self.hosts = hosts
        context = ssl.create_default_context()
        if "www.szft.gov.cn" in hosts:
            context.set_ecdh_curve("prime256v1")
        self.opener = build_opener(Redirect(hosts), HTTPSHandler(context=context))
        self.download_openers = {}
        # 这两个发布服务器的证书链缺少 SKI。采用 Python 3.12 的链兼容模式，
        # 仍强制可信 CA、有效期及主机名校验；兼容设置仅用于各自的域名。
        for host in hosts & {"www.hpa.gov.tw", "info.nhi.gov.tw"}:
            compatible = ssl.create_default_context()
            compatible.verify_flags &= ~ssl.VERIFY_X509_STRICT
            self.download_openers[host] = build_opener(Redirect({host}), HTTPSHandler(context=compatible))
        self.last_request = 0.0

    def get(self, url):
        check_url(url, self.hosts)
        for attempt in range(3):
            try:
                return self._get(url)
            except HTTPError as exc:
                retry_after = exc.headers.get("Retry-After", "")
                if attempt == 2 or exc.code not in (429, 500, 502, 503, 504):
                    raise
                if retry_after and (not retry_after.isdigit() or len(retry_after) > 2 or int(retry_after) > 30):
                    raise
                delay = int(retry_after) if retry_after else 2 ** (attempt + 1)
                exc.close()
            except (ConnectionError, TimeoutError, http.client.IncompleteRead) as exc:
                if attempt == 2:
                    raise
                delay = 2 ** (attempt + 1)
            except URLError as exc:
                if attempt == 2 or not isinstance(exc.reason, (TimeoutError, ConnectionError)):
                    raise
                delay = 2 ** (attempt + 1)
            time.sleep(delay)

    def _get(self, url):
        time.sleep(max(0, self.last_request + 1 - time.monotonic()))
        self.last_request = time.monotonic()
        req = Request(url, headers={"User-Agent": "MedkgResearch/1.0 (academic medical knowledge graph)"})
        opener = self.download_openers.get(urlsplit(url).hostname, self.opener)
        with opener.open(req, timeout=30) as r:
            if r.status != 200:
                raise ValueError(f"预期完整原件，实际 HTTP {r.status}")
            size = r.headers.get("Content-Length")
            if size is not None and int(size) > MAX_BYTES:
                raise ValueError("单件超过 64 MiB")
            data = r.read(MAX_BYTES + 1)
            if len(data) > MAX_BYTES:
                raise ValueError("单件超过 64 MiB")
            if size and len(data) != int(size):
                raise http.client.IncompleteRead(data, int(size) - len(data))
            if not data:
                raise ValueError("原件响应为空")
            return Response(data, r.headers.get("Content-Type", ""), r.url, r.headers.get_filename())


class Links(HTMLParser):
    def __init__(self, response):
        super().__init__()
        self.url = response.url
        self.links = []
        self.href = None
        self.label = []
        self.heading = []
        self.in_h1 = False
        self.in_article = False
        self.in_paragraph = False
        self.has_article_text = False
        self.feed(response.data.decode("utf-8-sig"))
        self.close()

    def handle_starttag(self, tag, attrs):
        if tag == "article":
            self.in_article = True
        if tag in ("p", "li") and self.in_article:
            self.in_paragraph = True
        if tag == "a":
            href = dict(attrs).get("href")
            self.href = urljoin(self.url, href).split("#")[0] if href else None
            self.label = []
        if tag == "h1":
            self.in_h1 = True

    def handle_data(self, text):
        if self.in_paragraph and re.search(r"[\u3400-\u9fff]", text):
            self.has_article_text = True
        if self.href:
            self.label.append(text)
        if self.in_h1:
            self.heading.append(text)

    def handle_endtag(self, tag):
        if tag == "article":
            self.in_article = False
        if tag in ("article", "p", "li"):
            self.in_paragraph = False
        if tag == "a" and self.href:
            self.links.append((self.href, " ".join("".join(self.label).split())))
            self.href = None
        if tag == "h1":
            self.in_h1 = False
