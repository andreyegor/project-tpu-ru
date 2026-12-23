"""Build from exported Git objects only; the repository never has host privileges."""
import io
import json
import os
import re
import shutil
import tarfile
from pathlib import Path

from common import (
    DEV_STATE,
    DOCKER,
    PROD_STATE,
    REMOTE,
    Stop,
    digest,
    execute,
    failure_kind,
    image_id,
    note,
    require,
    resource,
    run,
    secure,
)

FRONT = {"frontend": "frontend-main", "admin": "frontend-admin"}
BACKEND_FILES = {"dev": "7275663e583a08528112e77e4b4a27db70ec9e5a5e5791caa152fdf293989af8",
                 "prod": "3a20a6372182deba92a727374ea7d2de79a46b7090946d7476641657aa2e912e"}
WEB_DOCKER = """FROM node:22-alpine@sha256:83d923b3c7447fd998cbada9d918d67f64efc7375a104f4ce681f0e8cd496400 AS web
RUN mkdir /work && chown node:node /work
WORKDIR /work
USER node
ENV PATH=/home/node/bin:$PATH CI=true
RUN npm install -g --prefix=/home/node --no-audit --no-fund pnpm@10.34.10
COPY --chown=node:node . .
RUN pnpm install --frozen-lockfile
ARG APP
RUN pnpm --filter @tpu/$APP run build
FROM scratch
ARG APP
COPY --from=web /work/apps/$APP/dist/ /
"""


def extract(stream, root, public=False):
    """Accept only regular files/directories inside a newly allocated tree."""
    count = size = 0
    root = Path(root)
    require(root.resolve() == root and not any(root.iterdir()), "Export must start empty")
    with tarfile.open(fileobj=stream, mode="r|*") as archive:
        for item in archive:
            count += 1
            size += item.size
            path = Path(item.name)
            require(size < 384 * 1024 ** 2 and count < 30000 and not path.is_absolute()
                    and ".." not in path.parts and (item.isdir() or item.isfile()),
                    "Rejected link, unsafe path or oversized build output")
            target = root / path
            if item.isdir():
                target.mkdir(exist_ok=True, parents=True)
                continue
            require(path.parts and not any(x.startswith(".env") and x != ".env.example" for x in path.parts),
                    "Private dotenv files may not enter builds")
            target.parent.mkdir(parents=True, exist_ok=True)
            with target.open("xb") as out, archive.extractfile(item) as file:
                shutil.copyfileobj(file, out)
            target.chmod(0o644 if public or not (item.mode & 0o111) else 0o755)
    if public:
        for d, _, _ in os.walk(root):
            Path(d).chmod(0o755)
        require((root / "index.html").is_file() and 'id="root"' in (root / "index.html").read_text()
                and any((root / "assets").glob("*.js")), "Incomplete static export")


class Source:
    def __init__(self, site, existing=None):
        self.site = site
        self.branch = "dev" if site == "dev" else "main"
        self.state = DEV_STATE if site == "dev" else PROD_STATE
        self.command = ["git", "-c", "core.hooksPath=/dev/null", "-c", "protocol.file.allow=never",
                        "-c", "fetch.fsckObjects=true", "-c", "http.followRedirects=false"]
        if existing:
            require(os.geteuid() != 0, "Existing checkout used only for unprivileged tests")
            self.repo = existing
        else:
            self.repo = self.state / "upstream.git"
            if not self.repo.exists():
                run(*self.command, "init", "--bare", self.repo)
            secure(self.repo, private=True)

    def get(self, *args, **kwargs):
        return execute(*self.command, "-C", self.repo, *args, **kwargs).stdout

    def git(self, *args, **kwargs):
        return self.get(*args, **kwargs).decode().strip()

    def fetch(self, selected=None):
        ref = f"refs/remotes/origin/{self.branch}"
        self.git("fetch", "--no-tags", "--no-recurse-submodules", REMOTE,
                 f"+refs/heads/{self.branch}:{ref}", timeout=360)
        head = self.git("rev-parse", "--verify", ref + "^{commit}")
        sha = selected or head
        require(re.fullmatch("[a-f0-9]{40}", sha), "A full Git commit is required")
        if selected:
            self.git("merge-base", "--is-ancestor", selected, head)
        require(self.site == "dev" or selected is not None, "Production requires an explicit SHA")
        note(f"{self.branch}: {head}, selected {sha}")
        return sha

    def checkout(self, sha, paths, output):
        data = self.get("archive", "--format=tar", sha, "--", *paths, timeout=180)
        extract(io.BytesIO(data), output)

    def inputs(self, sha, client_id):
        def tree(name):
            return self.git("rev-parse", "--verify", f"{sha}:{name}")
        if self.site == "dev":
            for f in ("compose.yml", "db.dockerfile", ".dockerignore"):
                name = "infra/dev/" + f
                require(self.get("cat-file", "blob", f"{sha}:{name}") == resource(name),
                        f"{name} changed: host approval required")
        shared = [tree(n) for n in ("pnpm-lock.yaml", "package.json", "pnpm-workspace.yaml", "packages")]
        shared.extend([client_id, WEB_DOCKER, self.site])
        inputs = {name: digest(json.dumps(shared + [tree("apps/" + app)]))
                  for name, app in FRONT.items()}
        inputs["backend"] = digest(tree("apps/backend") + self.site + ":source-v1")
        inputs["migrations"] = tree("apps/backend/src/main/resources/db/migration")
        inputs["api"] = tree("contracts/openapi.yaml")
        return inputs


def backend_tree(source, sha, root):
    filename = "Dockerfile.dev" if source.site == "dev" else "Dockerfile"
    source.checkout(sha, ["apps/backend/" + path for path in (
        filename, ".dockerignore", "build.sbt", "project/build.properties",
        "project/plugins.sbt", "src/main")], root)
    app = root / "apps/backend"
    require(digest((app / filename).read_bytes()) == BACKEND_FILES[source.site], "Backend Dockerfile changed")
    require(list(app.glob("*.dockerignore")) == [app / ".dockerignore"]
            and digest((app / ".dockerignore").read_bytes()) ==
            "d894853e3c6e823419b39e5f0925e7fc0f3b4f4b88baaa0c462f39bc34e8d3ab",
            "Unexpected Docker context policy")
    return app, filename


def web_tree(source, sha, root, client_id):
    require(re.fullmatch("[a-zA-Z0-9_.-]{1,200}", client_id), "Invalid OAuth public client ID")
    source.checkout(sha, ["apps/frontend-main", "apps/frontend-admin", "packages",
                          "package.json", "pnpm-lock.yaml", "pnpm-workspace.yaml"], root)
    require(json.loads((root / "package.json").read_text())["packageManager"] == "pnpm@10.34.10",
            "Review changed pnpm version")
    for app in FRONT.values():
        path = root / "apps" / app
        values = {}
        for line in (path / ".env.example").read_text().splitlines():
            if not line.strip() or line.lstrip().startswith("#"):
                continue
            k, _, v = line.partition("=")
            require(re.fullmatch("VITE_[A-Z0-9_]+", k), "Unknown frontend variable")
            values[k] = v
        values.update(VITE_TPU_OAUTH_CLIENT_ID=client_id, VITE_API_BASE_URL="/api",
                      VITE_OAUTH_AUTHORIZE_URL="https://oauth.tpu.ru/authorize")
        require(all(k in ("VITE_TPU_OAUTH_CLIENT_ID", "VITE_OAUTH_AUTHORIZE_URL") or
                    re.fullmatch(r"/[A-Za-z0-9/_-]+", v) for k, v in values.items()), "Review public Vite inputs")
        (path / ".env.production").write_text("".join(f"{k}={v}\n" for k, v in values.items()))
        (path / ".env.production").chmod(0o644)
    (root / "Dockerfile").write_text(WEB_DOCKER)


def buildx(logfile, *args, hard=False):
    cache = ["--no-cache"] if hard else []
    for attempt in range(2):
        with logfile.open("ab") as log:
            position = log.tell()
            result = execute("docker", "buildx", "build", "--progress=plain", *cache, *args,
                             log=log, timeout=2100, check=False)
        if not result.returncode:
            return
        with logfile.open("rb") as log:
            log.seek(max(position, logfile.stat().st_size - 16000))
            label = failure_kind(log.read())
        if attempt or label not in (": network", ": dns"):
            raise Stop(f"Build failed{label}; see protected {logfile.name}")
        note("Retrying isolated build after transport failure" + label)


def backend(source, sha, work, log, hard=False, staging_tag=None):
    root = work / "server"
    root.mkdir()
    app, filename = backend_tree(source, sha, root)
    tag = f"{DOCKER}:" + (sha if source.site == "prod" else f"dev-{sha}")
    if staging_tag:
        require(source.site == "dev" and re.fullmatch(r"project-dev-candidate:[a-z0-9-]+", staging_tag),
                "Invalid staged image tag")
        tag = staging_tag
    note(f"Building {source.site} API from {sha}")
    buildx(log, "--load", "--label", f"org.opencontainers.image.revision={sha}",
           "-f", app / filename, "-t", tag, app, hard=hard)
    return image_id(tag)


def web(source, sha, client_id, work, log, targets, hard=False):
    exports = {}
    root = work / "web"
    root.mkdir()
    web_tree(source, sha, root, client_id)
    for name in targets:
        app = FRONT[name]
        note(f"Building {app} from {sha}")
        tar = work / f"{name}.tar"
        buildx(log, "--build-arg", "APP=" + app, "--output", f"type=tar,dest={tar}",
               "-f", root / "Dockerfile", root, hard=hard)
        dest = work / name
        dest.mkdir()
        with tar.open("rb") as stream:
            extract(stream, dest, public=True)
        exports[name] = dest
    return exports
