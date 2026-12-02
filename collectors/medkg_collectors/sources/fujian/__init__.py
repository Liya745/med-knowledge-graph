from medkg_collectors.common.documents import attachments

HOSTS = {"wjw.fujian.gov.cn"}
SCOPES = (("疾病及手术操作分类国家临床版", "https://wjw.fujian.gov.cn/xxgk/fgwj/zxwj/201904/t20190412_4848943.htm"),)


def plan(entry, client):
    yield from attachments(entry, "XLSX", client)
