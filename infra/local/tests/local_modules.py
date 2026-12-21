"""Load the standalone scripts without starting Docker or changing the working directory."""

import importlib.util
import sys
from pathlib import Path


def load_script(name):
    path = Path(__file__).resolve().parents[1] / name
    spec = importlib.util.spec_from_file_location(path.stem, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


stand = load_script("local-stand.py")
oauth = load_script("oauth-stub/server.py")
seed = load_script("scripts/seed.py")
# smoke.py imports its sibling as a top-level module when launched by the CLI.
previous_seed = sys.modules.get("seed")
sys.modules["seed"] = seed
try:
    smoke = load_script("scripts/smoke.py")
finally:
    if previous_seed is None:
        del sys.modules["seed"]
    else:
        sys.modules["seed"] = previous_seed
