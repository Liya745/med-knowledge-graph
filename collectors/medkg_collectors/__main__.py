"""列出采集器，或通过名称启动一个来源。"""
import argparse
import importlib

from .runner import main as run

SOURCES = {
    "china_cdc_health": "china_cdc.collector", "who": "who", "nhc": "nhc", "futian": "futian",
    "fujian": "fujian", "wikidata": "wikidata", "zhwiki": "zhwiki", "opencmkg": "opencmkg",
    "cblue": "cblue", "taiwan": "taiwan",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", choices=SOURCES)
    code = parser.parse_args().source
    module = importlib.import_module(".sources." + SOURCES[code], __package__)
    return run(code, module, argv=[])


if __name__ == "__main__":
    raise SystemExit(main())
