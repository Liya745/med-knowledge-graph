"""从主管部门发布页发现指定格式的附件，也可接受直接文件入口。"""
from pathlib import PurePosixPath
from urllib.parse import unquote, urlsplit

from .assets import Asset
from .transport import Links, check_url


def attachments(entry, fmt, client, required=True):
    parts = check_url(entry, client.hosts)
    suffix = "." + fmt.lower()
    if parts.path.lower().endswith(suffix):
        yield Asset(entry, fmt, filename=unquote(PurePosixPath(parts.path).name))
        return
    found = False
    for url, label in Links(client.get(entry)).links:
        target = urlsplit(url)
        if target.netloc in client.hosts and target.path.lower().endswith(suffix):
            check_url(url, client.hosts)
            name = label if label.lower().endswith(suffix) else unquote(PurePosixPath(target.path).name)
            yield Asset(url, fmt, label, name)
            found = True
    if required and not found:
        raise ValueError(f"发布页未发现 {fmt} 附件")
