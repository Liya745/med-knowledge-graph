from medkg_collectors.common.assets import Asset

REPO = "https://github.com/RuiqingDing/OpenCMKG"
RAW = "https://raw.githubusercontent.com/RuiqingDing/OpenCMKG/main/triples.txt"
HOSTS = {"github.com", "raw.githubusercontent.com"}


def plan(entry, options, client):
    if entry.rstrip("/") not in {REPO, RAW}:
        raise ValueError("需要 OpenCMKG 仓库或 triples.txt 原件入口")
    yield Asset(RAW, "TXT", "OpenCMKG 医学知识三元组", "triples.txt")
