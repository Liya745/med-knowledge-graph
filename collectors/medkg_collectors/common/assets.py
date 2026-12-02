"""原件元数据与格式校验；验证时始终保留下载的原始字节。"""
import ast
import csv
import io
import json
import re
import zipfile
from dataclasses import dataclass, field
from xml.etree import ElementTree as ET

from .transport import Links, MAX_BYTES, Response


@dataclass
class DiscoveryError:
    url: str
    reason: str
    stage: str = "discovery"


@dataclass
class Asset:
    url: str
    fmt: str
    title: str = ""
    filename: str = ""
    params: dict = field(default_factory=dict)
    records: int | None = None
    flagged_records: int = 0
    flagged_examples: list[int] = field(default_factory=list)
    category: str = ""
    parent_url: str = ""
    response: Response | None = None

    def flag(self, number):
        self.flagged_records += 1
        if len(self.flagged_examples) < 10:
            self.flagged_examples.append(number)


def has_cblue_annotations(member, row):
    """测试集通常没有金标；训练集和验证集按任务检查标注字段。"""
    if member.endswith("_test.json"):
        return True
    if member.startswith("CHIP-CDN/"):
        value = row.get("normalized_result")
        return isinstance(value, str) and bool(value.strip())
    if member.startswith("CMeEE/"):
        entities = row.get("entities")
        if not isinstance(entities, list):
            return False
        for entity in entities:
            if not isinstance(entity, dict):
                return False
            start, end = entity.get("start_idx"), entity.get("end_idx")
            if (type(start) is not int or type(end) is not int or not 0 <= start <= end < len(row["text"])
                    or not entity.get("type") or entity.get("entity") != row["text"][start:end + 1]):
                return False
        return True
    triples = row.get("spo_list")
    return isinstance(triples, list) and all(isinstance(t, dict) and t.get("subject")
                                            and t.get("predicate") and t.get("object") for t in triples)


def validate(asset, response):
    data = response.data
    fmt = asset.fmt
    if fmt == "HTML":
        if "text/html" not in response.content_type:
            raise ValueError("响应格式不是 HTML")
        if asset.response is None:
            page = Links(response)
            heading = "".join(page.heading).strip()
            if not re.search(r"[\u3400-\u9fff]", heading) or not page.has_article_text:
                raise ValueError("没有识别到中文专题标题或正文段落")
            asset.title = heading
    elif fmt in {"JPEG", "PNG", "GIF", "WEBP"}:
        # 疾控官网部分图片是 WebP 字节，URL 和 HTTP Content-Type 仍标为 PNG。
        signatures = {"JPEG": b"\xff\xd8\xff", "PNG": b"\x89PNG\r\n\x1a\n", "GIF": b"GIF8"}
        actual = next((kind for kind, prefix in signatures.items() if data.startswith(prefix)), None)
        if data.startswith(b"RIFF") and data[8:12] == b"WEBP":
            actual = "WEBP"
        if actual is None:
            raise ValueError("无法识别图片文件头")
        asset.fmt = actual
    elif fmt == "MP4":
        if data[4:8] != b"ftyp":
            raise ValueError("无法识别 MP4 文件头")
    elif fmt == "MP3":
        if not data.startswith(b"ID3") and not (data[:1] == b"\xff" and data[1:2] >= b"\xe0"):
            raise ValueError("无法识别 MP3 文件头")
    elif fmt in {"DOCX", "XLSX", "ODS"}:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            names = archive.namelist()
            marker = {"DOCX": "word/document.xml", "XLSX": "xl/workbook.xml", "ODS": "content.xml"}[fmt]
            if marker not in names:
                raise ValueError(f"缺少 {fmt} 文档结构")
            if sum(info.file_size for info in archive.infolist()) > 4 * MAX_BYTES:
                raise ValueError("文档解包校验超过 256 MiB")
            if archive.testzip() is not None:
                raise ValueError("文档成员 CRC 校验失败")
            if archive.getinfo(marker).file_size > MAX_BYTES:
                raise ValueError("文档主 XML 超过 64 MiB")
            root = ET.fromstring(archive.read(marker))
            required = {"DOCX": "body", "XLSX": "sheet", "ODS": "table"}[fmt]
            if root.find(".//{*}" + required) is None:
                raise ValueError(f"{fmt} 缺少正文或工作表")
            if fmt == "ODS" and (archive.getinfo("mimetype").file_size > 128 or
                                 archive.read("mimetype") != b"application/vnd.oasis.opendocument.spreadsheet"):
                raise ValueError("无效的 ODS 表格")
    elif fmt == "PDF":
        trailer = re.search(rb"startxref\s+(\d+)\s+%%EOF\s*\Z", data[-2048:])
        if not data.startswith(b"%PDF-") or trailer is None or int(trailer[1]) >= len(data):
            raise ValueError("无效或不完整的 PDF")
    elif fmt == "XML":
        root = ET.fromstring(data)
        page = root.find("{*}page")
        if (not root.tag.endswith("}mediawiki") or page is None or page.findtext("{*}ns") != "0"
                or not page.findtext("{*}title", "").strip() or page.find("{*}redirect") is not None
                or not page.findtext("{*}revision/{*}text", "").strip()):
            raise ValueError("导出结果缺少正文，或仍为重定向页")
        asset.title = page.findtext("{*}title") or asset.title
    elif fmt == "CSV":
        for encoding in ("utf-8-sig", "cp950"):
            try:
                text = data.decode(encoding)
                break
            except UnicodeDecodeError:
                continue
        else:
            raise ValueError("无法识别 CSV 编码")
        rows = csv.reader(io.StringIO(text, newline=""), strict=True)
        header = next(rows, [])
        if len(header) < 2 or text.lstrip().startswith("<"):
            raise ValueError("没有识别到 CSV 表头")
        count = 0
        for row in rows:
            if not row:
                continue
            if len(row) != len(header):
                raise ValueError(f"CSV 第 {rows.line_num} 行列数与表头不符")
            count += 1
        if not count:
            raise ValueError("CSV 缺少数据行")
        asset.records = count
    elif fmt == "TXT":
        if asset.filename == "entities_dict.txt":
            try:
                tree = ast.parse(data.decode("utf-8-sig"), mode="eval")
            except SyntaxError as exc:
                raise ValueError("OpenCMKG 实体词典未能解析") from exc
            # 上游用 Python 字面量表示词典，nan 是缺失值。仅在校验视图中转为 None。
            for node in ast.walk(tree):
                if isinstance(node, ast.List):
                    node.elts = [ast.Constant(None) if isinstance(value, ast.Name) and value.id == "nan"
                                 else value for value in node.elts]
            groups = ast.literal_eval(tree)
            if not isinstance(groups, dict) or not groups or any(
                not isinstance(key, str) or not isinstance(values, list)
                for key, values in groups.items()
            ):
                raise ValueError("OpenCMKG 实体词典格式无效")
            asset.records = 0
            for values in groups.values():
                # 来源将症状别名放在子数组中，计数时按原始顺序展开。
                stack = [iter(values)]
                while stack:
                    try:
                        value = next(stack[-1])
                    except StopIteration:
                        stack.pop()
                        continue
                    if isinstance(value, list):
                        stack.append(iter(value))
                        continue
                    asset.records += 1
                    if not isinstance(value, str) or not value.strip():
                        asset.flag(asset.records)
            return
        # 实体名称本身可以包含逗号；使用来源的英文关系标识分隔实体。
        relation = re.compile(r",[A-Za-z][A-Za-z_0-9]*,")
        count = 0
        for line in io.TextIOWrapper(io.BytesIO(data), encoding="utf-8-sig"):
            line = line.strip()
            if not line:
                continue
            fields = relation.split(line, maxsplit=1)
            count += 1
            if len(fields) != 2 or not all(f.strip() for f in fields):
                asset.flag(count)
        if count == asset.flagged_records:
            raise ValueError("文件没有可识别的完整三元组")
        asset.records = count
    elif fmt == "JSON" and asset.params.get("member"):
        # CMeEE 是 JSON 数组。CMeIE 虽使用 .json 扩展名，实际为逐行 JSON。
        text = data.decode("utf-8-sig").strip()
        if text.startswith("["):
            rows = json.loads(text)
            if not isinstance(rows, list) or not rows:
                raise ValueError("未识别到 CBLUE 样本文本")
        else:
            if not text:
                raise ValueError("CBLUE 原件为空")
            rows = (json.loads(line) for line in io.StringIO(text) if line.strip())
            asset.fmt = "JSONL"
        count = 0
        for count, row in enumerate(rows, 1):
            if not isinstance(row, dict) or not isinstance(row.get("text"), str) or not row["text"].strip():
                raise ValueError(f"CBLUE 第 {count} 条缺少样本文本")
            if not has_cblue_annotations(asset.params["member"], row):
                asset.flag(count)
        asset.records = count
    elif fmt == "JSON":
        document = json.loads(data)
        entities = document.get("entities", {}) if isinstance(document, dict) else {}
        qid = asset.filename.removesuffix(".json")
        entity = entities.get(qid, {}) if isinstance(entities, dict) else {}
        if not isinstance(entity, dict) or entity.get("type") != "item":
            raise ValueError("返回结果缺少所请求的 Wikidata 实体")
        labels = entity.get("labels", {})
        for lang in ("zh", "zh-hans", "zh-cn", "zh-hant"):
            if lang in labels:
                asset.title = labels[lang]["value"]
                break
    else:
        raise ValueError(f"未知的原件格式 {fmt}")
