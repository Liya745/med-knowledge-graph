from urllib.parse import unquote, urlencode

from medkg_collectors.common.assets import Asset
from medkg_collectors.common.transport import check_url
from medkg_collectors.common.wiki_category import members

HOSTS = {"zh.wikipedia.org", "dumps.wikimedia.org"}
OPTIONS = {"titles", "category"}
DUMPS = "https://dumps.wikimedia.org/zhwiki/latest/"


def plan(entry, options, client):
    parts = check_url(entry, HOSTS)
    if entry == DUMPS:
        default = []
    elif parts.hostname == "zh.wikipedia.org" and parts.path.startswith("/wiki/"):
        default = [unquote(parts.path[len("/wiki/"):]).replace("_", " ")]
    else:
        raise ValueError("需要中文维基百科条目或已登记的数据包目录入口")
    titles = options.get("titles", default)
    if "category" in options:
        if "titles" in options:
            raise ValueError("titles 和 category 请选择一种")
        titles = (page["title"] for page in members(options["category"], client))
    elif not isinstance(titles, list) or not titles:
        raise ValueError("请通过 titles 指定要导出的医学条目")
    for title in titles:
        if not isinstance(title, str) or not title.strip() or any(c in title for c in "|:#\r\n"):
            raise ValueError("titles 仅接受独立的百科正文条目名")
        query = urlencode(dict(action="query", titles=title, export=1, exportnowrap=1, format="xml", redirects=1))
        url = "https://zh.wikipedia.org/w/api.php?" + query
        yield Asset(url, "XML", title, title + ".xml")
