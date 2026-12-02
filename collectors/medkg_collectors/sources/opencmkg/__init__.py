from medkg_collectors.common.assets import Asset

HOSTS = {"raw.githubusercontent.com"}
BASE = "https://raw.githubusercontent.com/RuiqingDing/OpenCMKG/main/"
SCOPES = (("OpenCMKG 医学知识三元组", BASE + "triples.txt"),
          ("OpenCMKG 实体词典", BASE + "entities_dict.txt"),
          ("OpenCMKG 实体对齐人工标注", BASE + "manual_annotation.csv"))


def plan(entry, client):
    filename = entry.rsplit("/", 1)[-1]
    yield Asset(entry, filename.rsplit(".", 1)[-1].upper(), filename=filename)
