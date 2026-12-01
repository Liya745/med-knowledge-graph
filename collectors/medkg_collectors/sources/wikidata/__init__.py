import re

from medkg_collectors.common.assets import Asset
from medkg_collectors.common.transport import check_url
from medkg_collectors.common.wiki_category import members

HOSTS = {"www.wikidata.org", "zh.wikipedia.org"}
OPTIONS = {"ids", "category"}


def plan(entry, options, client):
    path = check_url(entry, {"www.wikidata.org"}).path
    match = re.fullmatch(r"/wiki/(?:Special:EntityData/)?(Q[1-9][0-9]*)(?:\.json)?", path)
    if not match:
        raise ValueError("需要 Wikidata Q 实体入口")
    ids = options.get("ids", [match[1]])
    if "category" in options:
        if "ids" in options:
            raise ValueError("ids 和 category 请选择一种")
        ids = (page.get("pageprops", {}).get("wikibase_item") for page in members(options["category"], client))
    elif not isinstance(ids, list) or not ids or not all(isinstance(q, str) and re.fullmatch(r"Q[1-9][0-9]*", q) for q in ids):
        raise ValueError("ids 必须是非空 Q 编号数组")
    for qid in ids:
        if qid is None:
            continue
        if not isinstance(qid, str) or not re.fullmatch(r"Q[1-9][0-9]*", qid):
            raise ValueError("分类数据含无效的 Wikidata 编号")
        yield Asset(f"https://www.wikidata.org/wiki/Special:EntityData/{qid}.json", "JSON", qid, qid + ".json")
