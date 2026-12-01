import hashlib
import io
from zipfile import ZipFile

from medkg_collectors.common.assets import Asset
from medkg_collectors.common.transport import MAX_BYTES, Response

HOSTS = {"github.com", "tianchi.aliyun.com", "paddlenlp.bj.bcebos.com"}
ENTRIES = {"https://github.com/CBLUEbenchmark/CBLUE", "https://tianchi.aliyun.com/dataset/95414",
           "https://tianchi.aliyun.com/dataset/95414/hasRank"}
OPTIONS = {"datasets", "splits"}
# PaddleNLP 数据加载器公布的 CBLUE v1 原包校验值。
PACKAGES = {"CMeEE": "2f21afc5d95918346b673f84eecd06b1", "CMeIE": "444569dfc31580c8cfa18843d0a1bd59",
            "CHIP-CDN": "e378d6bfe6740aadfb197ca352db3427"}


def selection(options, name, allowed):
    values = options.get(name, list(allowed))
    if not isinstance(values, list) or not values or not all(isinstance(v, str) and v in allowed for v in values):
        raise ValueError(f"{name} 必须是以下值组成的非空数组：{', '.join(allowed)}")
    return values


def plan(entry, options, client):
    if entry.rstrip("/") not in ENTRIES:
        raise ValueError("需要 CBLUE 官方仓库或天池 95414 入口")
    datasets = selection(options, "datasets", PACKAGES)
    splits = selection(options, "splits", ("train", "dev", "test"))
    for dataset in datasets:
        url = f"https://paddlenlp.bj.bcebos.com/datasets/cblue/{dataset}.zip"
        for split in splits:
            name = f"{dataset}_{split}.json"
            yield Asset(url, "JSON", f"{dataset} {split}", name, {"member": f"{dataset}/{name}"})


def read_member(asset, get_package):
    data = get_package(asset.url).data
    member = asset.params["member"]
    dataset = member.split("/")[0]
    if hashlib.md5(data).hexdigest() != PACKAGES[dataset]:
        raise ValueError("CBLUE v1 压缩包与发布的校验值不同")
    with ZipFile(io.BytesIO(data)) as archive:
        if archive.getinfo(member).file_size > MAX_BYTES:
            raise ValueError("CBLUE 成员超过单件大小上限")
        # ZIP 成员没有独立的 HTTP 响应头，格式由成员内容判定。
        return Response(archive.read(member), "", asset.url, asset.filename)
