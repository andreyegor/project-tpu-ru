"""Root-owned versioned operations and atomic static releases."""
import contextlib
import os
import secrets
import shutil
from pathlib import Path

from build import FRONT
from common import atomic, directory, note, now, require, run, secure


def protect_from_links(root):
    for ancestor in reversed([root] + list(root.parents)):
        secure(ancestor)


def webroot(site):
    require(site == "prod", "Only production uses the host publisher")
    return Path("/srv/project-prod/web")


def web_dirs(site):
    root = webroot(site)
    if site == "prod":
        # Only the web tree is readable; siblings use separate data owners and 0700.
        directory(root, 0o755)
    protect_from_links(root)
    for name in FRONT:
        directory(root / name, 0o755)
        directory(root / name / "releases", 0o755)
    directory(root / (site + "-backend"), 0o755)
    return root


def stage_static(site, sha, outputs):
    root = web_dirs(site)
    paths = {}
    for name, src in outputs.items():
        require(name in FRONT, "Unexpected frontend")
        parent = root / name / "releases"
        dest = parent / f"{now()}-{sha[:12]}-{secrets.token_hex(4)}"
        # The builder returns a validated tar stream, never a host-writable directory.
        shutil.copytree(src, dest)
        for d, _, files in os.walk(dest):
            Path(d).chmod(0o755)
            for file in files:
                (Path(d) / file).chmod(0o644)
        paths[name] = str(dest)
    return paths


def current(site):
    root = webroot(site)
    versions = {}
    for name in FRONT:
        link = root / name / "dist"
        if link.is_symlink():
            target = link.resolve(strict=True)
            require(target.parent == root / name / "releases" and (target / "index.html").is_file(),
                    "Invalid published static release")
            versions[name] = str(target)
        else:
            require(not link.exists(), "Unexpected static directory")
    return versions


def switch(root, name, dest):
    link = root / name / "dist"
    require(name in FRONT and (not link.exists() or link.is_symlink()), "Invalid dist path")
    if dest is None:
        link.unlink(missing_ok=True)
        return
    dest = secure(Path(dest), os.geteuid())
    require(dest.parent == root / name / "releases" and (dest / "index.html").is_file(),
            "Invalid release directory")
    tmp = link.with_name(".next-" + secrets.token_hex(6))
    try:
        tmp.symlink_to(dest)
        os.replace(tmp, link)
    finally:
        tmp.unlink(missing_ok=True)


@contextlib.contextmanager
def publish(site, releases, contract):
    root = webroot(site)
    old = current(site)
    spec = root / (site + "-backend") / "openapi.yaml"
    previous = spec.read_bytes() if spec.exists() else None
    touched = []
    require(contract.startswith(b"openapi:") and len(contract) > 1000, "Invalid OpenAPI")
    try:
        if previous != contract:
            atomic(spec, contract, 0o644)
        for name, target in releases.items():
            if old.get(name) != target:
                switch(root, name, target)
                touched.append(name)
        yield
    except BaseException:
        for name in reversed(touched):
            switch(root, name, old.get(name))
        if previous is not None:
            atomic(spec, previous, 0o644)
        else:
            spec.unlink(missing_ok=True)
        raise


def alert(site, problems):
    path = Path(f"/run/project-{site}-alert")
    message = "\n".join(f"{site.capitalize()} alert: {reason}" for reason in problems)
    if message:
        if not path.exists() or path.read_text().strip() != message:
            atomic(path, message + "\n", 0o644)
            run("logger", "-p", "daemon.err", "-t", f"project-{site}-watch", "--", message)
        note(message)
    elif path.exists():
        path.unlink()
        run("logger", "-p", "daemon.notice", "-t", f"project-{site}-watch", "Checks recovered")
    return not problems
