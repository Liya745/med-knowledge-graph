from urllib.parse import urlencode

from medkg_collectors.common.assets import Asset
from medkg_collectors.common.wiki_category import MEDICAL_CATEGORIES, members

HOSTS = {"zh.wikipedia.org"}
SCOPES = tuple((f"中文维基百科 · {name}", "https://zh.wikipedia.org/wiki/Category:" + name)
               for name in MEDICAL_CATEGORIES)


def plan(entry, client):
    for page in members(entry.rsplit(":", 1)[-1], client):
        title = page["title"]
        query = urlencode(dict(action="query", pageids=page["pageid"], export=1, exportnowrap=1,
                               format="xml", redirects=1))
        yield Asset("https://zh.wikipedia.org/w/api.php?" + query, "XML", title, title + ".xml")
