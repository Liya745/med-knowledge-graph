import json
import re

from medkg_collectors.common.assets import Asset
from medkg_collectors.common.transport import check_url

HOSTS = {"data.gov.tw", "www.hpa.gov.tw", "info.nhi.gov.tw"}
SCOPES = (("保健辟谣", "https://data.gov.tw/dataset/43338"),
          ("糖尿病尿液蛋白质检查率", "https://data.gov.tw/dataset/39209"))


def plan(entry, client):
    match = re.fullmatch(r"https://data\.gov\.tw/dataset/(43338|39209)/?", entry)
    if not match:
        raise ValueError("需要已登记的保健辟谣或糖尿病检查率数据集入口")
    dataset_id = match[1]
    api = "https://data.gov.tw/api/v2/rest/dataset/" + dataset_id
    metadata = json.loads(client.get(api).data)
    result = metadata.get("result")
    if metadata.get("success") is not True or not isinstance(result, dict) or str(result.get("datasetId")) != dataset_id:
        raise ValueError("平台未返回指定数据集元数据")
    expected = {"43338": "ODS", "39209": "CSV"}[dataset_id]
    found = False
    for resource in result["distribution"]:
        if resource["resourceFormat"].upper() == expected:
            url = resource["resourceDownloadUrl"]
            check_url(url, HOSTS)
            yield Asset(url, expected, result["title"], result["title"] + "." + expected.lower())
            found = True
    if not found:
        raise ValueError(f"数据集元数据缺少 {expected} 资源")
