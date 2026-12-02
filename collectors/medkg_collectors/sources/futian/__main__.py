from medkg_collectors.runner import main
from medkg_collectors.sources import futian as source


if __name__ == "__main__":
    raise SystemExit(main("futian", source))
