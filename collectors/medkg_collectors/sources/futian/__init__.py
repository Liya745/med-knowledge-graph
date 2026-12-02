import re
from collections import deque

from medkg_collectors.common.assets import DiscoveryError
from medkg_collectors.common.documents import attachments
from medkg_collectors.common.transport import ERRORS, Links

HOSTS = {"www.szft.gov.cn"}
INDEX = "https://www.szft.gov.cn/bmxx_qt/jkjy/tzgg/"
SCOPES = (("福田健康教育通知与宣传资料", INDEX),)
DETAIL = re.compile(re.escape(INDEX) + r"content/post_\d+\.html")
PAGINATION = re.compile(re.escape(INDEX) + r"index(?:_\d+)?\.html")
TOPIC = re.compile(r"宣教|宣传|科普|健康素养|防治|糖尿病|营养|疫苗")
EXCLUDE = re.compile(r"采购|招标|中标|征集|聘用|人员|公示|策划制作|服务项目")


def plan(entry, client):
    queue = deque([entry])
    visited = {entry, INDEX + "index.html"}
    notices = set()
    while queue:
        url = queue.popleft()
        try:
            links = Links(client.get(url)).links
        except ERRORS as exc:
            yield DiscoveryError(url, str(exc))
            continue
        if not any(DETAIL.fullmatch(link) for link, _ in links):
            yield DiscoveryError(url, "未识别通知列表")
        for link, title in links:
            if PAGINATION.fullmatch(link) and link not in visited:
                visited.add(link)
                queue.append(link)
            if DETAIL.fullmatch(link) and TOPIC.search(title) and not EXCLUDE.search(title) and link not in notices:
                notices.add(link)
                try:
                    yield from attachments(link, "DOCX", client, required=False)
                except ERRORS as exc:
                    yield DiscoveryError(link, str(exc))
