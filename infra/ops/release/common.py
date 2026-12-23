"""Host-side helpers. Keep command output and secret values out of the journal."""
import contextlib
import datetime as dt
import fcntl
import hashlib
import json
import os
import re
import shlex
import socket
import stat
import subprocess as sp
import sys
import tempfile
import time
import zipfile
from pathlib import Path

REMOTE = "https://github.com/andreyegor/project-tpu-ru.git"
DEV = "devproject.red.tpu.ru"
PROD = "project.red.tpu.ru"
OPS = Path("/opt/project-ops")
UNITS = Path("/etc/systemd/system")
DEV_DIR = Path("/opt/project-dev")
PROD_DIR = Path("/opt/project/prod")
ACCESS = Path("/opt/project-access")
KOMODO = Path("/opt/komodo")
SERVICE = Path("/usr/local/sbin")
DEV_STATE = Path("/var/lib/project-dev-deploy")
PROD_STATE = Path("/var/lib/project-prod-deploy")
DOCKER = "andreevegortpu/showcase-backend"
ENV = {"PATH": "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
       "HOME": "/root" if os.geteuid() == 0 else str(Path.home()),
       "LC_ALL": "C.UTF-8", "GIT_TERMINAL_PROMPT": "0", "DEBIAN_FRONTEND": "noninteractive"}
IMAGES = {
    "postgres:17-alpine": "84962f84a57fd2e6333de040999ad81cb6497e10bbf428579955fec06c5db325",
    "ghcr.io/goauthentik/server:2026.11.1": "14657b22a2a406c7f33bf4884c6bef5ae69ac328fd9e8df183adccd9b28f1c9d",
    "quay.io/oauth2-proxy/oauth2-proxy:v7.15.6": "c3415e8660af553f5e18f5d90db050614c02493c0ac6260ac59442f6d9b12048",
    "mongo:8.0": "409c6c0c62512e19f2b24460e17d5114ed147d555ef4b782d72c902cb816c81c",
    "ghcr.io/moghtech/komodo-core:2.4.0": "696ccc8a657c7ebb1020ef3adfd4c02e360f11bd9f58867b01adc36c6bd871aa",
    "ghcr.io/moghtech/komodo-periphery:2.4.0": "f7bc1821f469c3e689411467685d210a785e6a76cc51337113dbced26a5ddef3",
    "dbgate/dbgate:7.4.0": "f418a3d654a1de7ec62a46f35d3ac0926c6e175a4c2193620fa1e3819ef25668",
    "getmeili/meilisearch:v1.15.2": "fe500cf9cca05cb9f027981583f28eccf17d35d94499c1f8b7b844e7418152fc",
    "michaelf34/infinity:0.0.77-cpu": "94db836145f609c508f3f296f3b9bd0e78ae088025e879664d073dfd9f929e96",
    "scalarapi/api-reference:0.6.41": "a5d306ad810f6aeb76837ac30b57973f39f675216075c94cb9c0135b5fe6cc91",
    "amir20/dozzle:v11.6.5": "bfde342a8916fcba51c8cd78b6c695c93f6dc467155563c7b46c0b334caa1d4a",
}
APP_IMAGES = tuple(IMAGES)[6:]
TPU = ("TPU_OAUTH_CLIENT_ID", "TPU_OAUTH_CLIENT_SECRET", "TPU_API_KEY")


class Stop(RuntimeError):
    """Safe message for the operator; never include arbitrary command arguments."""


def require(ok, reason):
    if not ok:
        raise Stop(reason)


def now():
    return dt.datetime.now(dt.timezone.utc).strftime("%Y%m%dT%H%M%SZ")


def note(message):
    print(now(), message, flush=True)


def digest(data):
    if isinstance(data, str):
        data = data.encode()
    return hashlib.sha256(data).hexdigest()


def resource(name):
    with zipfile.ZipFile(sys.argv[0]) as pkg:
        return pkg.read(name)


def text(name):
    return resource(name).decode()


def execute(*cmd, data=None, cwd=None, extra=None, timeout=120, check=True, log=None):
    if isinstance(data, str):
        data = data.encode()
    args = dict(cwd=cwd, env=ENV | (extra or {}), timeout=timeout, input=data,
                stdin=sp.DEVNULL if data is None else None, stdout=sp.PIPE, stderr=sp.PIPE)
    if log:
        args.update(stdout=log, stderr=sp.STDOUT)
    try:
        p = sp.run([str(c) for c in cmd], **args)
    except sp.TimeoutExpired:
        raise Stop(f"{Path(cmd[0]).name}: timed out") from None
    if check and p.returncode:
        reason = failure_kind(p.stderr or b"")
        raise Stop(f"{Path(cmd[0]).name} failed (exit {p.returncode}){reason}")
    return p


def failure_kind(output):
    """Expose fixed diagnostic labels only, never upstream output or arguments."""
    output = output.lower()
    for label, needles in (
        ("dns", [b"resolve host", b"resolve hostname", b"temporary failure resolving", b"name resolution",
                 b"no such host", b"could not resolve", b"unknownhostexception", b"eai_again"]),
        ("docker rate limit", [b"toomanyrequests", b"pull rate limit"]),
        ("disk", [b"no space left"]),
        ("network", [b"timed out", b"connection refused", b"network is unreachable", b"connection reset",
                     b"i/o timeout", b"unexpected eof", b"tls handshake timeout"]),
        ("certificate", [b"certificate verify", b"self signed certificate", b"unable to verify", b"pkix path"]),
        ("compose health", [b"unhealthy", b"dependency failed", b"is restarting"]),
        ("permissions", [b"permission denied", b"operation not permitted"]),
        ("image", [b"no such image", b"not found: manifest", b"pull access denied"]),
        ("configuration", [b"invalid reference format", b"invalid interpolation", b"required variable"]),
        ("not found", [b"no such file", b"not found"]),
    ):
        if any(word in output for word in needles):
            return ": " + label
    return ""


def run(*cmd, **kwargs):
    return execute(*cmd, **kwargs).stdout.decode().strip()


def ok(*cmd, **kwargs):
    return execute(*cmd, **kwargs, check=False).returncode == 0


def wait(test, seconds, description, interval=2):
    end = time.monotonic() + seconds
    while True:
        try:
            if test():
                return
        except (Stop, OSError, ValueError, KeyError):
            pass
        if time.monotonic() >= end:
            raise Stop(description + ": readiness timeout")
        time.sleep(interval)


def secure(path, owner=0, private=False):
    path = Path(path)
    st = path.lstat()
    require(path.resolve() == path and st.st_uid == owner and
            not (st.st_mode & (0o077 if private else 0o022)) and
            (stat.S_ISDIR(st.st_mode) or (stat.S_ISREG(st.st_mode) and st.st_nlink == 1)),
            f"Check owner, type and permissions: {path}")
    return path


def directory(path, mode=0o700):
    path = Path(path)
    require(path.is_absolute() and path.resolve() == path, "Refusing linked directory")
    if not path.exists():
        require(path.parent.is_dir(), f"Parent missing: {path.parent}")
        path.mkdir(mode=mode)
        path.chmod(mode)
    secure(path, os.geteuid(), private=mode == 0o700)
    return path


def atomic(path, data, mode=0o600, owner=None):
    path = Path(path)
    require(path.resolve() == path and (not path.exists() or
            (path.is_file() and path.stat().st_nlink == 1)), f"Refusing unsafe file: {path.name}")
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as out:
        tmp = Path(out.name)
        try:
            out.write(data.encode() if isinstance(data, str) else data)
            out.flush()
            if owner is not None:
                os.fchown(out.fileno(), *owner)
            os.fchmod(out.fileno(), mode)
            os.fsync(out.fileno())
            os.replace(tmp, path)
            fd = os.open(path.parent, os.O_DIRECTORY)
            try:
                os.fsync(fd)
            finally:
                os.close(fd)
        finally:
            tmp.unlink(missing_ok=True)


def put_json(path, object_, **kwargs):
    atomic(path, json.dumps(object_, sort_keys=True, indent=2) + "\n", **kwargs)


def envfile(path, values):
    for k, v in values.items():
        require(re.fullmatch(r"[A-Z][A-Z0-9_]*", k) and isinstance(v, str)
                and not any(c in v for c in "\x00'\\\r\n"), "Invalid dotenv key or value")
    atomic(path, "".join(f"{k}='{v}'\n" for k, v in values.items()))


def read_env(path, owner=0):
    result = {}
    for line in secure(path, owner, private=True).read_text().splitlines():
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        key, eq, val = line.partition("=")
        parsed = shlex.split(val)
        require(eq and len(parsed) == 1 and key not in result and re.fullmatch(r"\w+", key),
                "Unexpected dotenv format")
        result[key] = parsed[0]
    return result


@contextlib.contextmanager
def lock(path, blocking=False):
    path = Path(path)
    fdno = os.open(path, os.O_APPEND | os.O_CREAT | os.O_WRONLY | os.O_NOFOLLOW, 0o600)
    with os.fdopen(fdno, "a") as fd:
        info = os.fstat(fd.fileno())
        require(stat.S_ISREG(info.st_mode) and info.st_nlink == 1 and info.st_uid == os.geteuid()
                and not info.st_mode & 0o022, "Unsafe lock file")
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | (0 if blocking else fcntl.LOCK_NB))
        except BlockingIOError:
            raise Stop("Another release owns the deployment lock") from None
        yield


def compose(directory_, *args, timeout=240, **kwargs):
    return run("docker", "compose", "--env-file", ".env", "-f", "compose.yml",
               *args, cwd=directory_, timeout=timeout, **kwargs)


def inspect(name, template):
    return run("docker", "inspect", "-f", template, name)


def image_id(name):
    return run("docker", "image", "inspect", "--format", "{{.Id}}", name)


def pin(image):
    wanted = "sha256:" + IMAGES[image]
    def matches():
        result = execute("docker", "image", "inspect", "-f", "{{json .RepoDigests}}", image, check=False)
        return result.returncode == 0 and any(v.endswith("@" + wanted) for v in json.loads(result.stdout))
    require(matches(), f"Unapproved or missing image: {image}")
    return image_id(image)


def app_check(host, path, client=None, expected=200, api_port=None):
    args = ["curl", "-q", "--noproxy", "*", "-sS", "--max-time", "10",
            "-w", "\n%{http_code} %{content_type}"]
    if client:
        args.extend(["--cert", client[0], "--key", client[1]])
    if api_port:
        args.append(f"http://127.0.0.1:{api_port}{path}")
    else:
        args.extend(["--resolve", f"{host}:443:127.0.0.1", f"https://{host}{path}"])
    reply = execute(*args, timeout=14).stdout
    body, _, footer = reply.rpartition(b"\n")
    code, _, mime = footer.decode().partition(" ")
    require(int(code) == expected, f"{host}{path} returned {code}, expected {expected}")
    if expected != 200:
        return True
    if path == "/":
        require(mime.startswith("text/html") and b'id="root"' in body, "Unexpected SPA content")
    elif path.startswith("/api/"):
        require(mime.startswith("application/json"), "Unexpected API response type")
        payload = json.loads(body)
        if path == "/api/sprints/current":
            require(isinstance(payload, list) and payload and isinstance(payload[0], dict), "No current sprint")
        else:
            require(isinstance(payload, dict) and isinstance(payload.get("hits"), list)
                    and isinstance(payload.get("total"), int), "Invalid catalog response")
    return True


API_PATHS = ("/api/sprints/current", "/api/projects?limit=1", "/api/projects?limit=1&q=project")


def api_ready(port=8080):
    return all(app_check("local backend", p, api_port=port) for p in API_PATHS)


def sql(site, query, user=None, container=None):
    user = user or ("docker" if site == "dev" else "postgres")
    return run("docker", "exec", "-i", container or f"{site}-backend-postgres-1", "psql", "-XqAtw",
               "-v", "ON_ERROR_STOP=1", "-U", user, "-d", "mydb", data=query)


def migrations(site):
    history = sql(site, """SELECT count(*) FILTER (WHERE NOT success),
        count(*) FILTER (WHERE success), max(installed_rank),
        (SELECT count(*) FROM pg_extension WHERE extname IN ('vector','pg_trgm','pg_cron')),
        (SELECT count(*) FROM cron.job WHERE active AND username='project_app')
        FROM public.flyway_schema_history;""")
    failed, passed, rank, exts, jobs = map(int, history.split("|"))
    require(failed == 0 and passed >= 14 and exts == 3 and jobs == 2, "Flyway/extension/cron check failed")
    return {"count": passed, "rank": rank, "history": digest(sql(site,
            "SELECT version,checksum,success FROM public.flyway_schema_history ORDER BY installed_rank;"))}


def unit(action, *units, timeout=120):
    return run("systemctl", action, *units, timeout=timeout)


def controlled_host(site):
    global SITE, INFRA
    SITE, INFRA = site_config("site"), site_config("infra_sha")
    require(os.geteuid() == 0 and SITE == site, "Root on the expected VM is required")
    import ipaddress
    require(socket.gethostname() == site_config("hostname") and re.fullmatch("[a-f0-9]{40}", INFRA),
            "Wrong VM or infrastructure revision")
    addr = str(ipaddress.IPv4Address(site_config("ipv4")))
    require(re.search(r"\binet " + re.escape(addr) + r"/", run("ip", "-4", "-o", "addr", "show")),
            "Wrong VM address")


def event_error(err):
    trace = err.__traceback__
    frames = []
    while trace:
        frames.append(f"{Path(trace.tb_frame.f_code.co_filename).name}:{trace.tb_lineno}")
        trace = trace.tb_next
    return (str(err) if type(err) == Stop else type(err).__name__) + " " + " ".join(frames[-6:])


def site_config(key):
    """Read approved local values only from the protected host inventory."""
    directory = secure(Path("/etc/project-ops"), private=True)
    data = json.loads(secure(directory / "site.json", private=True).read_text())
    value = data.get(key)
    require(isinstance(value, str) and value.strip() and value == value.strip(), "Check site.json: " + key)
    return value


SITE = None
INFRA = None
