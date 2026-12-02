from medkg_collectors.runner import main
from medkg_collectors.sources import taiwan as source


if __name__ == "__main__":
    raise SystemExit(main("taiwan", source))
