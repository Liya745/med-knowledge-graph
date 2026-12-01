from medkg_collectors.common.documents import attachments
from medkg_collectors.common.transport import check_url

HOSTS = {"www.nhc.gov.cn"}


def plan(entry, options, client):
    parts = check_url(entry, HOSTS)
    if not (parts.path.startswith(("/wjw/", "/ylyjs/")) or
            (parts.path.startswith("/cms-search/downFiles/") and parts.path.lower().endswith(".pdf"))):
        raise ValueError("入口不属于已登记的发布栏目")
    yield from attachments(entry, "PDF", client)
