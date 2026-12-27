"""Build a production zipapp from reviewed Git blobs. Never read a live .env."""
import argparse
import hashlib
import subprocess
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
RELEASE = "infra/ops/release/"
MODULES = ("__main__.py", "build.py", "common.py", "host.py", "production.py")


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT)


def package(site, revision, output):
    tree = git("rev-parse", "--verify", "--end-of-options", revision + "^{tree}").decode().strip()

    def blob(path):
        return git("cat-file", "blob", tree + ":" + path)

    files = {"target": site.encode(), "tree": tree.encode()}
    for name in MODULES:
        files[name] = blob(RELEASE + name)
    resource = "infra/prod/compose.yml"
    files[resource] = blob(resource)
    with zipfile.ZipFile(output, "x") as archive:
        for name, data in sorted(files.items()):
            if name.endswith(".py"):
                compile(data, name, "exec")
            archive.writestr(zipfile.ZipInfo(name), data, compress_type=zipfile.ZIP_DEFLATED)
    print(hashlib.sha256(output.read_bytes()).hexdigest(), output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("site", choices=["prod"])
    parser.add_argument("output", type=Path)
    parser.add_argument("--ref", default="HEAD")
    args = parser.parse_args()
    package(args.site, args.ref, args.output)
