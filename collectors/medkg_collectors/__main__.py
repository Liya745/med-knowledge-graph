"""按 manifest.json 中的采集器编码启动对应模块。"""
import argparse
import runpy
import sys

from .registry import find_module


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", help="采集器编码")
    try:
        module = find_module(parser.parse_args().source)
    except ValueError as exc:
        parser.error(str(exc))
    sys.argv = [module]
    runpy.run_module(module, run_name="__main__")


if __name__ == "__main__":
    main()
