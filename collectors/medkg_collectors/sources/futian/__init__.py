from medkg_collectors.common.documents import attachments
from medkg_collectors.common.transport import check_url

HOSTS = {"www.szft.gov.cn"}


def plan(entry, options, client):
    parts = check_url(entry, HOSTS)
    if not (parts.path.startswith("/bmxx_qt/jkjy/") or parts.path.startswith("/attachment/")):
        raise ValueError("入口不属于已登记的发布栏目")
    yield from attachments(entry, "DOCX", client)
