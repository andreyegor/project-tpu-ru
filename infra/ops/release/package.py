"""Build a site-specific zipapp from reviewed Git blobs. Never read a live .env."""
import argparse
import hashlib
import os
import subprocess
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
RELEASE = "infra/ops/release/"
COMMON = ("__main__.py", "build.py", "common.py", "host.py")
DEV = ("access.py", "deploy-action.ts", "dev_app.py", "dev_backup.py", "dev_release.py",
       "dev_services.py", "development.py", "komodo.py", "maintenance.py", "monitor.py",
       "panel_sso.py", "panel_ui.py", "web_panels.py")


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT)


def package(site, revision, output):
    tree = git("rev-parse", "--verify", "--end-of-options", revision + "^{tree}").decode().strip()

    def blob(path):
        return git("cat-file", "blob", tree + ":" + path)

    files = {"target": site.encode(), "tree": tree.encode()}
    modules = (*COMMON, *DEV) if site == "dev" else (*COMMON, "production.py")
    for name in modules:
        files[name] = blob(RELEASE + name)
    files[f"infra/{site}/compose.yml"] = blob(f"infra/{site}/compose.yml")
    if site == "dev":
        for path in ("dev/.env.example", "dev/db.dockerfile", "dev/.dockerignore",
                     "access/compose.yml", "deploy/compose.yml", "deploy/maintenance/actions.toml",
                     "deploy/maintenance/maintenance.sh"):
            files["infra/" + path] = blob("infra/" + path)
        for folder, suffixes in (
            ("infra/access/nginx/", (".conf", ".html")),
            ("infra/access/authentik/", (".py", ".yaml")),
            (RELEASE + "terminal/", (".py", ".service", ".socket", "/apparmor")),
            (RELEASE + "sso/", (".service", ".socket", ".timer")),
        ):
            for path in git("ls-tree", "--name-only", tree, folder).decode().splitlines():
                if path.endswith(suffixes) and not path.endswith("/check.py"):
                    files[path.removeprefix(RELEASE)] = blob(path)
        with tempfile.TemporaryDirectory() as work:
            for path in git("ls-tree", "--name-only", tree, RELEASE + "sso/").decode().splitlines():
                if path.endswith((".go", "/go.mod", "/go.sum")) and not path.endswith("_test.go"):
                    (Path(work) / Path(path).name).write_bytes(blob(path))
            subprocess.run(["go", "build", "-mod=readonly", "-trimpath", "-buildvcs=false",
                            "-ldflags=-s -w -buildid=", "-o", "broker", "."], check=True, cwd=work,
                           env=dict(os.environ, GOOS="linux", GOARCH="amd64", CGO_ENABLED="0", GOWORK="off"))
            files["sso/broker"] = (Path(work) / "broker").read_bytes()
    with zipfile.ZipFile(output, "x") as archive:
        for name, data in sorted(files.items()):
            if name.endswith(".py"):
                compile(data, name, "exec")
            archive.writestr(zipfile.ZipInfo(name), data, compress_type=zipfile.ZIP_DEFLATED)
    print(hashlib.sha256(output.read_bytes()).hexdigest(), output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("site", choices=["dev", "prod"])
    parser.add_argument("output", type=Path)
    parser.add_argument("--ref", default="HEAD")
    args = parser.parse_args()
    package(args.site, args.ref, args.output)
