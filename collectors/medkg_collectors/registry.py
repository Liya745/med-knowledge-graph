"""读取部署目录中的描述文件。扫描阶段不加载采集器代码。"""
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parent / "sources"
CODE = re.compile(r"[a-z][a-z0-9_]{0,63}")


def module_code(directory):
    manifest = directory / "manifest.json"
    entry = directory / "__main__.py"
    if not CODE.fullmatch(directory.name) or directory.is_symlink() or directory.resolve().parent != ROOT:
        raise ValueError("无效的采集器目录")
    for path in (manifest, entry):
        if not path.is_file() or path.is_symlink() or path.resolve().parent != directory:
            raise ValueError(f"入口或描述文件无效: {path.name}")
    if manifest.stat().st_size > 65536:
        raise ValueError("manifest.json 超过 64 KiB")
    code = json.loads(manifest.read_text(encoding="utf-8"))["collector"]["code"]
    if not isinstance(code, str) or not CODE.fullmatch(code):
        raise ValueError("无效的采集器编码")
    return code


def find_module(code):
    matches = []
    for directory in ROOT.iterdir():
        if not (directory / "manifest.json").is_file():
            continue
        try:
            if module_code(directory) == code:
                matches.append(directory.name)
        except (OSError, ValueError, KeyError, TypeError):
            continue
    if len(matches) != 1:
        raise ValueError(f"采集器编码不存在或冲突: {code}")
    return "medkg_collectors.sources." + matches[0]
