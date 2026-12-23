"""The only application Compose on dev."""
import io
import json
import os
import re
import tarfile
from pathlib import Path

from common import (
    APP_IMAGES,
    DOCKER,
    TPU,
    api_ready,
    compose,
    digest,
    execute,
    image_id,
    inspect,
    migrations,
    pin,
    read_env,
    require,
    resource,
    run,
    secure,
    site_config,
    sql,
    text,
)
from common import DEV_DIR as ROOT

PROJECT = "dev-backend"
SOURCES = ("compose.yml", "db.dockerfile", ".dockerignore")
IMAGES = dict(zip(("dbgate", "meilisearch", "sentence-transformer", "scalar", "dozzle"), APP_IMAGES))
SERVICES = ("postgres", *IMAGES, "backend")
PORTS = {"backend": ("8080/tcp", 8080), "dbgate": ("3000/tcp", 8081),
         "scalar": ("8080/tcp", 8082), "dozzle": ("8080/tcp", 8083)}
VOLUMES = {"postgres": ("pg-data", "/var/lib/postgresql"), "backend": ("backend-uploads", "/app/uploads"),
           "dbgate": ("dbgate-data", "/root/.dbgate"), "meilisearch": ("meili-data", "/meili_data"),
           "sentence-transformer": ("infinity-cache", "/app/.cache"), "dozzle": ("dozzle-data", "/data")}
SECRETS = ("TOKENS_SECRET_KEY", "TOKENS_ENCRYPTION_KEY", "MEILISEARCH_API_KEY", *TPU)
LOG_ROTATION = Path("/etc/project-dev-sso/dozzle-sso.json")


def container(service, project=PROJECT):
    require(service in SERVICES and project == PROJECT, "Invalid dev service")
    return project + "-" + service + "-1"


def running_env(service, project=PROJECT):
    return dict(pair.split("=", 1) for pair in json.loads(inspect(container(service, project), "{{json .Config.Env}}")))


def dozzle_hash(project=PROJECT):
    data = execute("docker", "cp", container("dozzle", project) + ":/data/users.yml", "-").stdout
    require(len(data) < 65536, "Review Dozzle credentials")
    with tarfile.open(fileobj=io.BytesIO(data)) as archive:
        members = archive.getmembers()
        require(len(members) == 1 and members[0].isfile(), "Unexpected Dozzle users file")
        users = archive.extractfile(members[0]).read().decode()
    accounts = re.findall(r"(?m)^([ ]+)([^ \n:]+):\s*$", users)
    hashes = re.findall(r"""(?m)^[ ]+password: ['"]?(\$2[aby]\$[0-9]{2}\$[A-Za-z0-9./]{53})['"]?[ ]*$""", users)
    require(len(hashes) == len(accounts) == 1 and accounts[0][1] == "admin", "Unexpected Dozzle accounts")
    return hashes[0]


def validate_volumes(project=PROJECT):
    for svc, (name, mount) in VOLUMES.items():
        volume = project + "_" + name
        info = run("docker", "volume", "inspect", "-f",
                   '{{.Driver}} {{index .Labels "com.docker.compose.project"}} {{json .Options}}', volume)
        require(info in ("local " + project + " null", "local " + project + " {}"), "Unexpected dev volume: " + name)
        mounts = json.loads(inspect(container(svc, project), "{{json .Mounts}}"))
        require(any(m.get("Name") == volume and m["Type"] == "volume" and m["Destination"] == mount and m["RW"]
                    for m in mounts), "Wrong volume: " + name)


def history():
    actual = sql("dev", """SELECT system_identifier, (SELECT oid FROM pg_database WHERE datname='mydb')
                          FROM pg_control_system();""")
    require(actual == site_config("dev_cluster"), "PostgreSQL cluster or mydb identity changed")
    require(sql("dev", """
SELECT count(*) FROM pg_roles WHERE rolname IN ('project_app','project_dbgate') AND rolcanlogin
AND NOT (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls);
SELECT count(*) FROM pg_tables WHERE schemaname='public' AND tableowner <> 'project_app';
SELECT count(*) FROM information_schema.role_table_grants WHERE grantee='project_dbgate'
AND table_name IN ('sessions','oauth_sessions','flyway_schema_history');
""") == "2\n0\n0", "Dev database roles changed")
    return migrations("dev")


def verify_images():
    postgres = site_config("dev_postgres_image")
    require(image_id("dev-backend-postgres") == postgres, "Postgres image needs explicit approval")
    return {"postgres": postgres, **{svc: pin(img) for svc, img in IMAGES.items()}}


def validate(root=ROOT):
    secure(root, os.geteuid(), True)
    require(set(p.name for p in root.iterdir()) == {*SOURCES, "infra.sha", ".env"}, "Unexpected dev runtime files")
    for name in SOURCES:
        require(secure(root / name, os.geteuid()).read_bytes() == resource("infra/dev/" + name),
                "Unapproved dev file: " + name)
    env = read_env(root / ".env", os.geteuid())
    expected = {s.partition("=")[0] for s in text("infra/dev/.env.example").splitlines() if s and s[0] != "#"}
    require(set(env) == expected | {"BACKEND_TAG"} and all(env.values())
            and re.fullmatch("dev-[a-f0-9]{40}", env["BACKEND_TAG"]), "Unexpected application environment")
    compose(root, "config", "--quiet")
    require(set(compose(root, "config", "--services").splitlines()) == set(SERVICES), "Wrong dev service list")
    return env


def raw_fingerprint(env):
    return digest(json.dumps({k: v for k, v in env.items() if k != "BACKEND_TAG"}, sort_keys=True) +
                  "".join(digest(resource("infra/dev/" + file)) for file in SOURCES))


def fingerprint(env):
    # Preserve immutable release receipts across this one authorized bcrypt
    # rotation. Every other config byte must match both recorded digests.
    actual = raw_fingerprint(env)
    if not os.path.lexists(LOG_ROTATION):
        return actual
    rotation = json.loads(secure(LOG_ROTATION, os.geteuid(), True).read_bytes())
    require(env["DOZZLE_PASSWORD_HASH"] == rotation["active"] and actual == rotation["after"]
            and rotation["original"] != rotation["active"] and rotation["before"] != actual
            and raw_fingerprint({**env, "DOZZLE_PASSWORD_HASH": rotation["original"]}) == rotation["before"],
            "Review the approved Dozzle credential rotation")
    return rotation["before"]


def check_dependencies(project=PROJECT):
    require(inspect(container("postgres", project), "{{.State.Health.Status}}") == "healthy", "Postgres health")
    for svc, port in (("meilisearch", 7700), ("sentence-transformer", 7997)):
        run("docker", "exec", container(svc, project), "curl", "-qfsS", "--max-time", "5", "-o", "/dev/null",
            f"http://127.0.0.1:{port}/health", timeout=10)
    return True


def panels():
    for port, path, codes in [(8081, "/database/", ("401", "200", "302")),
                              (8082, "/", ("200",)), (8083, "/logs/", ("302", "307", "200", "401"))]:
        code = run("curl", "-qsS", "--noproxy", "*", "--max-time", "6", "-o", "/dev/null", "-w", "%{http_code}",
                   "http://127.0.0.1:" + str(port) + path)
        require(code in codes, f"Panel {port} returned {code}")
    return True


def up(*services, recreate=False, root=ROOT):
    flags = ["--force-recreate"] if recreate else []
    compose(root, "up", "-d", "--no-build", "--no-deps", "--pull", "never", *flags, *services, timeout=240)


def live(image, env, deep=True, root=ROOT, project=PROJECT):
    require(root == ROOT and project == PROJECT, "Wrong application target")
    expected = {**verify_images(), "backend": image}
    require(image_id(DOCKER + ":" + env["BACKEND_TAG"]) == image, "Dev tag drift")
    ids = {}
    for svc in SERVICES:
        name = container(svc, project)
        state = inspect(name, '{{.Id}} {{.Image}} {{.State.Status}} {{.HostConfig.Privileged}} '
                        '{{index .Config.Labels "com.docker.compose.project"}} '
                        '{{index .Config.Labels "com.docker.compose.project.config_files"}} '
                        '{{.HostConfig.NetworkMode}}').split()
        require(state[1:] == [expected[svc], "running", "false", project, str(root / "compose.yml"), project + "_default"],
                "Check current image, config or state of " + svc)
        ids[svc] = state[0]
        ports = json.loads(inspect(name, "{{json .HostConfig.PortBindings}}")) or {}
        want = {}
        if svc in PORTS:
            port, public = PORTS[svc]
            want[port] = [{"HostIp": "127.0.0.1", "HostPort": str(public)}]
        require(ports == want, "Unexpected host port: " + svc)
        if deep:
            mounts = json.loads(inspect(name, "{{json .Mounts}}")) or []
            for m in mounts:
                allowed = ((svc in VOLUMES and m["Type"] == "volume" and m.get("Name") == project + "_" + VOLUMES[svc][0])
                           or (svc == "dozzle" and not m["RW"] and m["Type"] == "bind" and
                               (m["Destination"] == "/data/users.yml" or
                                m["Destination"] == "/var/run/docker.sock" and m["Source"] in ("/run/docker.sock", "/var/run/docker.sock"))))
                require(allowed, "Review dev mount: " + svc)
            if svc == "dozzle":
                require(any(m["Destination"] == "/var/run/docker.sock" for m in mounts), "Dozzle socket policy")
    if deep:
        validate_volumes(project=project)
        api = running_env("backend", project)
        require(all(env[k] == api[k] for k in SECRETS) and
                api["JDBC_DATABASE_URL"].endswith("?user=project_app&password=" + env["APP_DB_PASSWORD_URLENCODED"]),
                "Dev API runtime environment mismatch")
        panel = running_env("dozzle", project)
        require(panel["DOZZLE_FILTER"] == "label=com.docker.compose.project=" + project and
                panel["DOZZLE_ENABLE_ACTIONS"] == panel["DOZZLE_ENABLE_SHELL"] == "false" and
                panel["DOZZLE_AUTH_PROVIDER"] == "simple" and dozzle_hash(project) == env["DOZZLE_PASSWORD_HASH"],
                "Review Dozzle scope")
        require(running_env("dbgate", project)["USER_pg1"] == "project_dbgate", "DbGate must not use database administrator")
        run("docker", "exec", container("backend", project), "sh", "-ec", 'test "$(id -u)" = 10001 && test -w "$UPLOAD_DIR"')
    check_dependencies(project)
    panels()
    api_ready(8080)
    return ids
