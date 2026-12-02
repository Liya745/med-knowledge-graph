from medkg_collectors.runner import main
from medkg_collectors.sources import fujian as source


if __name__ == "__main__":
    raise SystemExit(main("fujian", source))
