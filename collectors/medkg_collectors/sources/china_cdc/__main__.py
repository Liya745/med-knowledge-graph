from medkg_collectors.runner import main
from . import collector as source


if __name__ == "__main__":
    raise SystemExit(main("china_cdc_health", source))
