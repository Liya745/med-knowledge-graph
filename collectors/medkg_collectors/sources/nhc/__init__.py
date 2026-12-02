from medkg_collectors.common.documents import attachments

HOSTS = {"www.nhc.gov.cn"}
SCOPES = (
    ("成人糖尿病食养指南问答", "https://www.nhc.gov.cn/wjw/c100378/202301/7faed9993c9b45aea158c5335346f282/files/1732844468167_10535.pdf"),
    ("成人肥胖食养指南", "https://www.nhc.gov.cn/cms-search/downFiles/cbd48e38de3d4b8bb3e2093c9fbd43a5.pdf"),
    ("成人高尿酸血症与痛风食养指南", "https://www.nhc.gov.cn/cms-search/downFiles/5d8a03a81dd949158e7d66283c0f1849.pdf"),
    ("高尿酸血症营养和运动指导原则", "https://www.nhc.gov.cn/ylyjs/gzdt/202407/256b4eb8398440a8811344c7be50a333/files/1734003012304_36543.pdf"),
)


def plan(entry, client):
    yield from attachments(entry, "PDF", client)
