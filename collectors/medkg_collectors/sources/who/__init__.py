import re
from urllib.parse import urlsplit

from medkg_collectors.common.assets import Asset
from medkg_collectors.common.transport import Links

HOSTS = {"www.who.int"}
INDEX = "/zh/news-room/fact-sheets"
DETAIL = re.compile(re.escape(INDEX) + r"/detail/[\w().%-]+")
SCOPES = (("WHO 中文实况报道", "https://www.who.int" + INDEX),)


def plan(entry, client):
    found = False
    for url, title in Links(client.get(entry)).links:
        parts = urlsplit(url)
        if parts.netloc in HOSTS and DETAIL.fullmatch(parts.path) and not parts.query:
            yield Asset(url, "HTML", title)
            found = True
    if not found:
        raise ValueError("索引页未识别到中文实况报道链接")
