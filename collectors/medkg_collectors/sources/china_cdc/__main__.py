"""从标准输入读取 v1 任务，逐行输出 UTF-8 JSON 事件。"""

import argparse
import base64
import json
import sys

from .collector import collect


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--preview", action="store_true", help="验证抓取，只显示元数据与字节数")
    args = parser.parse_args()
    sys.stdout.reconfigure(encoding="utf-8")
    try:
        task = json.load(sys.stdin.buffer)
    except (ValueError, UnicodeError) as exc:
        parser.exit(2, f"Invalid task JSON: {exc}\n")

    def emit(event, body):
        if body is not None:
            event["byte_length"] = len(body)
            if args.preview:
                event["event"] = "preview"
            else:
                event["content_base64"] = base64.b64encode(body).decode("ascii")
        print(json.dumps(event, ensure_ascii=False), flush=True)

    return collect(task, emit)


if __name__ == "__main__":
    sys.exit(main())
