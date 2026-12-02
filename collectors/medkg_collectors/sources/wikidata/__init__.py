import re

from medkg_collectors.common.assets import Asset
from medkg_collectors.common.wiki_category import MEDICAL_CATEGORIES, members

HOSTS = {"www.wikidata.org", "zh.wikipedia.org"}
SCOPES = tuple((f"Wikidata · {name}", "https://zh.wikipedia.org/wiki/Category:" + name)
               for name in MEDICAL_CATEGORIES)


def plan(entry, client):
    for page in members(entry.rsplit(":", 1)[-1], client):
        qid = page.get("pageprops", {}).get("wikibase_item")
        if not isinstance(qid, str) or not re.fullmatch(r"Q[1-9][0-9]*", qid):
            continue
        yield Asset(f"https://www.wikidata.org/wiki/Special:EntityData/{qid}.json", "JSON",
                    page["title"], qid + ".json")
