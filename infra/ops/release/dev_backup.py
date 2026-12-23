"""Independent, locally verified dev backups. Never mounts production archives."""
import hashlib
import json
import os
import re
import subprocess as sp
import sys
import tarfile
import tempfile
import time
from contextlib import contextmanager
from pathlib import Path

from common import (
    ACCESS,
    DEV_DIR,
    DEV_STATE,
    ENV,
    INFRA,
    KOMODO,
    Stop,
    atomic,
    digest,
    directory,
    envfile,
    image_id,
    inspect,
    lock,
    note,
    now,
    ok,
    pin,
    put_json,
    read_env,
    require,
    run,
    secure,
    site_config,
    wait,
)

PROJECTS = {"dev": "dev-backend", "access": "access", "komodo": "komodo"}
SOURCE = {"dev": DEV_DIR, "access": ACCESS, "komodo": KOMODO}
DEST = {key: Path("/var/backups/project-" + key) for key in PROJECTS}
AGE = Path("/usr/bin/age")
def checksum(path):
    with path.open("rb") as fp:
        return hashlib.file_digest(fp, "sha256").hexdigest()


def export(path, *cmd, data=None):
    with path.open("xb") as out:
        try:
            result = sp.run([str(c) for c in cmd], env=ENV, input=data, stdout=out, stderr=sp.PIPE,
                            stdin=sp.DEVNULL if data is None else None, timeout=480)
        except sp.TimeoutExpired:
            raise Stop("Backup export timeout") from None
        require(result.returncode == 0 and out.tell() > 0, "Backup export failed: " + path.name)


def feed(path, *cmd):
    with path.open("rb") as fp:
        result = sp.run([str(c) for c in cmd], env=ENV, stdin=fp, stdout=sp.DEVNULL, stderr=sp.PIPE, timeout=480)
        require(result.returncode == 0, "Restore verification failed: " + path.name)


@contextmanager
def disposable(image, *args):
    target = run("docker", "run", "--rm", "-d", "--pull=never", "--network", "none",
                 "--log-driver", "none", "--memory", "2g", "--cpus", "2", "--pids-limit", "256",
                 "--label", "project-dev.restore-check=true", *args, timeout=75)
    require(re.fullmatch("[0-9a-f]{64}", target), "Restore container ID")
    try:
        require(inspect(target, "{{.Image}}") == image_id(image) and
                inspect(target, "{{.HostConfig.NetworkMode}}") == "none", "Unisolated restore target")
        yield ["docker", "exec", "-i", target]
    finally:
        run("docker", "rm", "-f", target, check=False)


def postgres(project, stage, app):
    service = project + "-postgres-1"
    user, db = ("docker", "mydb") if app else ("authentik", "authentik")
    image = inspect(service, "{{.Image}}")
    require(inspect(service, '{{index .Config.Labels "com.docker.compose.project"}}') == project,
            "PostgreSQL project mismatch")
    dump, roles = stage / (db + ".pgdump"), stage / "roles.sql"
    export(roles, "docker", "exec", service, "pg_dumpall", "-U", user, "--roles-only", "--no-role-passwords")
    export(dump, "docker", "exec", service, "pg_dump", "-U", user, "-Fc", "-d", db)
    require(dump.stat().st_size > 1024 and f"CREATE ROLE {user};" in roles.read_text(), "Incomplete PostgreSQL dump")
    pgdata = "/var/lib/postgresql" if app else "/var/lib/postgresql/data"
    cron = ["-c", "shared_preload_libraries=pg_cron", "-c", "cron.database_name=mydb",
            "-c", "cron.launch_active_jobs=off"] if app else []
    with disposable(image, "--tmpfs", pgdata + ":rw,size=1g", "-e", "POSTGRES_HOST_AUTH_METHOD=trust",
                    "-e", "POSTGRES_USER=" + user, "-e", "POSTGRES_DB=postgres", image, "postgres",
                    "-c", "listen_addresses=", *cron) as cmd:
        wait(lambda: ok(*cmd, "grep", "-qx", "postgres", "/proc/1/comm") and
             ok(*cmd, "pg_isready", "-q", "-U", user, "-d", "postgres"), 80, "Restore PostgreSQL")
        client = ["psql", "-XqAtw", "-v", "ON_ERROR_STOP=1", "-U", user, "-d"]
        run(*cmd, *client, "postgres", data=roles.read_text().replace(f"CREATE ROLE {user};\n", "", 1))
        feed(dump, *cmd, "pg_restore", "--exit-on-error", "--create", "-U", user, "-d", "postgres")
        if app:
            require(run(*cmd, *client, db, data="SHOW cron.launch_active_jobs;") == "off", "Cron must stay off")
            query = """
SELECT count(*) FROM pg_tables WHERE schemaname='public' AND tableowner='project_app';
SELECT count(*) FROM flyway_schema_history WHERE success;
SELECT count(*) FROM flyway_schema_history WHERE NOT success;
SELECT count(*) FROM pg_extension WHERE extname IN ('vector','pg_trgm','pg_cron');
SELECT count(*) FROM cron.job WHERE active AND username='project_app';
SELECT count(*) FROM pg_roles WHERE rolname IN ('project_app','project_dbgate') AND NOT rolsuper;
"""
        else:
            query = """
SELECT count(*) FROM django_migrations;
SELECT count(*) FROM authentik_core_user WHERE username='akadmin' AND is_active;
SELECT count(*) FROM authentik_core_group WHERE name IN
 ('tpu-dev-testers','tpu-dev-admins','tpu-dev-analysts','tpu-dev-developers') AND NOT is_superuser;
SELECT count(*) FROM authentik_core_source WHERE slug='tpu' AND enabled;
SELECT count(*) FROM authentik_core_provider p JOIN authentik_providers_oauth2_oauth2provider o
 ON o.provider_ptr_id=p.id JOIN authentik_core_application a ON a.provider_id=p.id
 WHERE p.name='TPU dev gateway' AND a.slug='tpu-dev-access';
SELECT count(*) FROM authentik_core_group WHERE name='tpu-initial-admin-granted';
"""
        actual = run(*cmd, *client, db, data=query)
        require(actual == run("docker", "exec", "-i", service, *client, db, data=query), "Restore statistics mismatch")
        rows = [int(n) for n in actual.splitlines()]
        if app:
            require(rows[0] > 0 and rows[1] >= 14 and rows[2:] == [0, 3, 2, 2], "Dev restore invariants")
        else:
            require(rows[0] >= 809 and rows[1:5] == [1, 4, 1, 1] and rows[5] in (0, 1), "IdP restore invariants")


def mongo(project, stage, env):
    service = project + "-mongo-1"
    image = pin("mongo:8.0")
    require(inspect(service, "{{.Image}}") == image, "Unexpected MongoDB image")
    archive = stage / "komodo.archive"
    # No database passwords in process arguments or container logs.
    export(archive, "docker", "exec", "-i", service, "mongodump", "--quiet", "--archive",
           "--username=komodo", "--authenticationDatabase=admin", "--config=/dev/stdin", "--db=komodo",
           data=json.dumps({"password": env["KOMODO_DATABASE_PASSWORD"]}).encode())
    with disposable(image, "--tmpfs", "/data/db:rw,size=1g", "--tmpfs", "/data/configdb:rw,size=64m",
                    image, "mongod", "--quiet", "--bind_ip", "127.0.0.1", "--wiredTigerCacheSizeGB", "0.25") as cmd:
        shell = ["mongosh", "--quiet", "komodo", "--eval"]
        wait(lambda: ok(*cmd, *shell, "quit(db.adminCommand({ping:1}).ok===1 ? 0 : 1)"), 60, "Isolated MongoDB")
        feed(archive, *cmd, "mongorestore", "--quiet", "--archive", "--nsInclude=komodo.*", "--stopOnError")
        run(*cmd, *shell, """
for (const [k,v] of [['User',{username:'admin'}],['Server',{name:'project-dev-vm'}],
                     ['ApiKey',{name:'dev-host-operations',enabled:true}]]) {
    if (db.getCollection(k).countDocuments(v)!==1) quit(2);
}
for (const name of ['dev-deploy','dev-maintenance-status','dev-maintenance-on','dev-maintenance-off']) {
    if (db.getCollection('Action').countDocuments({name})!==1) quit(3);
}
""")
        operators = stage / "panel-operators.json"
        if operators.exists():
            state = json.loads(operators.read_bytes())
            ids = sorted(a["id"] for a in state["operators"].values())
            server = state.get("terminal")
            require(ids and all(re.fullmatch(r"[a-f0-9]{24}", i) for i in ids + ([server] if server else [])),
                    "Unexpected operator or terminal identity in archive")
            run(*cmd, *shell, "const ids=" + json.dumps(ids) + ";const agent=" + json.dumps(server) + ";\n" + """
const users = db.getCollection('User').find({username:/^tpu-web-/}).toArray();
if (users.length !== ids.length || users.some(u=>u.admin || u.super_admin || !u.enabled ||
    !ids.includes(u._id.toHexString()))) quit(4);
const servers = db.getCollection('Server').find({name:'dev-terminal'}).toArray();
if (servers.length !== Number(!!agent) || (agent && servers[0]._id.toHexString() !== agent)) quit(5);
""")


def volume(project, name, stage):
    vol = project + "_" + name
    require(run("docker", "volume", "inspect", "-f", '{{index .Labels "com.docker.compose.project"}}', vol)
            == project, "Unexpected volume owner")
    cmd = ["docker", "run", "--rm", "-i", "--network", "none", "--pull=never", "--read-only",
           "--security-opt=no-new-privileges", "--cap-drop=ALL", "--cap-add=DAC_READ_SEARCH",
           "--log-driver=none", "--mount", f"type=volume,source={vol},target=/snapshot,readonly",
           "--tmpfs", "/var/lib/postgresql", "--entrypoint", "tar", "dev-backend-postgres", "-C", "/snapshot"]
    archive = stage / (name + ".tgz")
    export(archive, *cmd, "--one-file-system", "--numeric-owner", "-czf", "-", ".")
    with tarfile.open(archive, mode="r:gz") as files:
        count = 0
        for member in files:
            p = Path(member.name)
            media = name == "authentik-data" and p == Path("media") and member.issym() and member.linkname == "/media"
            require(not p.is_absolute() and ".." not in p.parts and (member.isfile() or member.isdir() or media),
                    "Unsafe volume archive entry")
            if member.isfile() and member.size:
                count += 1
        if name.endswith("-keys"):
            require(count > 0, "Missing Komodo recovery key")
    feed(archive, *cmd, "--numeric-owner", "-dzf", "-")


def verify_archive(path, owner=0):
    secure(path, owner, True)
    sidecar = secure(Path(str(path) + ".sha256"), owner, True)
    require(sidecar.read_text() == checksum(path) + "  " + path.name + "\n", "Backup checksum mismatch")
    with path.open("rb") as fp:
        require(fp.readline(40) == b"age-encryption.org/v1\n", "Not an age backup")


def controller_files(source, stage):
    """Rebuild the broker from the dev and Komodo archives, keeping their secrets separate."""
    import panel_sso as sso
    from terminal import controller, lifecycle
    operators = source / sso.OPERATORS
    if not operators.exists():
        return
    state = sso.file(operators)
    atomic(stage / operators.name, secure(operators, os.geteuid(), True).read_bytes())
    if not state.get("terminal"):
        return
    config = lifecycle.CONFIG
    saved = sso.file(config / lifecycle.KEYS.name)
    public = secure(config / "core.pub", os.geteuid()).read_text()
    secret = secure(config / "agent.key", os.geteuid(), True).read_bytes()
    require(saved["server"] == state["terminal"] and saved["agent"] == controller.public(state["terminal_public"])
            and saved["core"] == public == controller.public(state["core_public"])
            and saved["digest"] == digest(secret), "Wrong native Periphery key archive")
    atomic(stage / "terminal-agent.key", secret)
    atomic(stage / "terminal-core.pub", public)
    put_json(stage / "terminal-identity.json", saved)


def snapshot(kind):
    require(kind in PROJECTS and os.geteuid() == 0, "Wrong backup destination")
    secure(AGE)
    recipient = site_config(kind + "_age_recipient")
    require(re.fullmatch(r"age1[a-z0-9]{58}", recipient), "Invalid backup recipient")
    require(ok(AGE, "--version"), "Backup encryption is unavailable")
    project = PROJECTS[kind]
    source = SOURCE[kind]
    destination = directory(DEST[kind])
    name = f"{kind}-{now()}.tar.age"
    output = destination / name
    require(not output.exists(), "Backup timestamp collision")
    note("Checking isolated restore: " + kind)
    with lock(destination / ".lock"), tempfile.TemporaryDirectory(dir="/dev/shm") as scratch, \
            tempfile.TemporaryDirectory(dir=destination) as sealed:
        stage = Path(scratch)
        env = read_env(source / ".env", os.geteuid())
        if kind == "access":
            env["INITIAL_ADMIN_TPU_USER_ID"] = ""
            env["INITIAL_ADMIN_TPU_UNTIL"] = ""
        if kind == "komodo":
            require(not env.get("PERIPHERY_ONBOARDING_KEY"), "Registration still active")
            from komodo import HOST_FILE
            atomic(stage / HOST_FILE, secure(source / HOST_FILE, os.geteuid(), True).read_bytes())
            controller_files(source, stage)
        envfile(stage / ".env", env)
        for f in ("compose.yml", "infra.sha"):
            atomic(stage / f, secure(source / f, os.geteuid()).read_bytes())
        atomic(stage / "operations.pyz", secure(Path(sys.argv[0]).absolute(), os.geteuid(), True).read_bytes())
        if kind == "access":
            for name_ in ("dev-access.yaml", "tpu_app.py", "tpu_bootstrap.py", "tpu_source.py",
                          "panel_policy.py", "provision.py", "user_settings.py"):
                atomic(stage / name_, secure(source / "authentik" / name_, os.geteuid()).read_bytes())
        if kind == "dev":
            from dev_app import LOG_ROTATION, fingerprint
            if LOG_ROTATION.exists():
                receipt = DEV_STATE / "releases-v2/release.json"
                require(fingerprint(env) == json.loads(secure(receipt, private=True).read_bytes())["config"],
                        "Review Dozzle credential backup")
                atomic(stage / LOG_ROTATION.name, secure(LOG_ROTATION, private=True).read_bytes())
            for name_ in ("db.dockerfile", ".dockerignore"):
                atomic(stage / name_, secure(source / name_).read_bytes())
            receipt = DEV_STATE / "releases-v2/release.json"
            if receipt.exists():
                atomic(stage / "release.json", secure(receipt, private=True).read_bytes())
        if kind == "komodo":
            mongo(project, stage, env)
        else:
            postgres(project, stage, kind == "dev")
        for name_ in {"dev": ("backend-uploads", "dbgate-data"),
                      "access": ("authentik-media", "authentik-data"),
                      "komodo": ("core-keys", "periphery-keys")}[kind]:
            volume(project, name_, stage)
        put_json(stage / "manifest.json", {"project": project, "time": now(), "infra": INFRA,
                                          "files": {p.name: checksum(p) for p in stage.iterdir()}})
        # Only ciphertext reaches persistent backup storage. Keep age recovery keys offline.
        target = Path(sealed) / name
        run("bash", "-euo", "pipefail", "-c", 'tar -C "$1" -cf - . | "$2" -r "$3" -o "$4"',
            "encrypt", stage, AGE, recipient, target, timeout=600)
        target.chmod(0o600)
        atomic(Path(str(target) + ".sha256"), checksum(target) + "  " + name + "\n")
        verify_archive(target, os.geteuid())
        os.replace(target, output)
        os.replace(Path(str(target) + ".sha256"), Path(str(output) + ".sha256"))
        verify_archive(output, os.geteuid())
        put_json(destination / "latest.json", {"name": name, "verified": now()})
        for old in sorted(destination.glob(kind + "-*.tar.age"))[:-7]:
            if re.fullmatch(kind + r"-\d{8}T\d{6}Z\.tar\.age", old.name) and old != output:
                secure(old, os.geteuid(), True).unlink()
                secure(Path(str(old) + ".sha256"), os.geteuid(), True).unlink()
    note("Verified isolated restore and encrypted archive: " + name)
    return output


def fresh(kind, full=False):
    dest = secure(DEST[kind], private=True)
    name = json.loads(secure(dest / "latest.json", private=True).read_text())["name"]
    require(re.fullmatch(kind + r"-\d{8}T\d{6}Z\.tar\.age", name), "Invalid backup receipt")
    file = secure(dest / name, private=True)
    require(-60 < time.time() - file.stat().st_mtime < 26 * 3600 and file.stat().st_size > 1024,
            "Missing or stale " + kind + " backup")
    if full:
        verify_archive(file)
    return True
