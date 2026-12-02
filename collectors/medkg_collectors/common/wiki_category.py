"""按中文维基百科分类发现正文标题和关联的 Wikidata Q 编号。"""
import json
from urllib.parse import urlencode

MEDICAL_CATEGORIES = ("糖尿病", "肥胖", "高血压", "传染病", "癌症", "疫苗")


def members(category, client):
    if not isinstance(category, str) or not category.strip() or any(c in category for c in "|:#\r\n"):
        raise ValueError("category 需要单个分类名，例如 糖尿病")
    params = dict(action="query", format="json", formatversion=2, generator="categorymembers",
                  gcmtitle="Category:" + category.strip(), gcmnamespace=0, gcmlimit=50,
                  prop="pageprops", ppprop="wikibase_item")
    cursors = set()
    found = False
    while True:
        url = "https://zh.wikipedia.org/w/api.php?" + urlencode(params)
        result = json.loads(client.get(url).data)
        if not isinstance(result, dict) or "error" in result:
            raise ValueError("维基分类查询失败")
        for page in result.get("query", {}).get("pages", []):
            if page.get("ns") == 0 and page.get("title"):
                found = True
                yield page
        more = result.get("continue")
        if more is None:
            break
        cursor = more.get("gcmcontinue")
        if not cursor or cursor in cursors:
            raise ValueError("维基分类分页游标缺失或重复")
        cursors.add(cursor)
        params.update(gcmcontinue=cursor, **{"continue": more["continue"]})
    if not found:
        raise ValueError("该分类未返回正文条目，请检查分类名")
