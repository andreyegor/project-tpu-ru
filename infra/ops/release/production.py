"""Manual main releases and operating checks on an already provisioned production host."""
import json
import re
import shutil
import tempfile
import time
from pathlib import Path

from build import FRONT, Source, backend, web
from common import (
    API_PATHS,
    APP_IMAGES,
    DOCKER,
    INFRA,
    PROD,
    api_ready,
    app_check,
    atomic,
    compose,
    envfile,
    image_id,
    inspect,
    lock,
    migrations,
    note,
    now,
    ok,
    pin,
    put_json,
    read_env,
    require,
    resource,
    run,
    secure,
    site_config,
    sql,
    unit,
    wait,
)
from common import PROD_DIR as ROOT
from common import PROD_STATE as STATE
from host import alert, publish, stage_static

DATA = Path("/srv/project-prod")
CERT = Path("/etc/letsencrypt/live") / PROD / "fullchain.pem"
DOMAINS = (PROD, "adm." + PROD)
DB_BACKUPS = Path("/var/backups/project-prod-postgres")
FILES = Path("/var/backups/project-prod-uploads")
SERVICES = ("postgres", "meilisearch", "sentence-transformer", "backend")


def check_disk():
    disk = site_config("disk_uuid")
    for path in (Path("/srv"), DATA, *(DATA / d for d in
                                      ("postgresql", "meilisearch", "uploads", "infinity-cache"))):
        require(path.is_dir() and path.resolve() == path, "Missing or linked production data path")
        require(run("findmnt", "-n", "-o", "UUID", "-T", path) == disk, "Incorrect production filesystem")
    require((DATA / "postgresql/18/docker/PG_VERSION").read_text().strip() == "18",
            "Existing PostgreSQL 18 cluster required")
    require(shutil.disk_usage("/srv").free > 3 * 1024 ** 3, "Low disk space on prod")


def check_stack():
    check_disk()
    require(secure(ROOT / "compose.yml").read_bytes() == resource("infra/prod/compose.yml"),
            "Production Compose diverged")
    require(image_id("prod-backend-postgres") == secure(STATE / "postgres.image", private=True).read_text().strip(),
            "Check production PostgreSQL image")
    for image in APP_IMAGES[1:3]:
        pin(image)


def verify_data(image):
    expected = {"postgres": {"postgresql": "/var/lib/postgresql", "db": "/docker-entrypoint-initdb.d"},
                "meilisearch": {"meilisearch": "/meili_data"}, "backend": {"uploads": "/app/uploads"},
                "sentence-transformer": {"infinity-cache": "/app/.cache"}}
    for svc, mounts in expected.items():
        container = "prod-backend-" + svc + "-1"
        actual = json.loads(inspect(container, "{{json .Mounts}}"))
        require(len(actual) == len(mounts) and all(m["Type"] == "bind" for m in actual), f"{svc} mount type")
        require({(m["Source"], m["Destination"], m["RW"]) for m in actual} ==
                {(str((ROOT if name == "db" else DATA) / name), dest, name != "db") for name, dest in mounts.items()},
                f"{svc} storage mismatch")
        require(inspect(container, "{{.State.Health.Status}}") == "healthy", f"{svc} unhealthy")
    require(inspect("prod-backend-backend-1", "{{.Image}}") == image, "Unexpected API image")
    require(sql("prod", "SHOW data_directory;") == "/var/lib/postgresql/18/docker", "Wrong PostgreSQL storage")
    require(sql("prod", "SET ROLE project_app; SELECT current_user;", "project_admin") == "project_app",
            "Admin SET ROLE check failed")
    sql("prod", "SELECT count(*) FROM analytics.project_counts; SELECT count(*) FROM analytics.application_counts;",
        "project_analyst")
    checks = sql("prod", """SELECT has_table_privilege('project_analyst','public.users','select'),
        has_table_privilege('project_analyst','public.sessions','select'),
        has_table_privilege('project_analyst','public.projects','insert,update,delete'),
        has_schema_privilege('project_analyst','public','create'),
        has_schema_privilege('project_analyst','analytics','create'),
        pg_has_role('project_analyst','project_app','member');""")
    require(checks == "f|f|f|f|f|f", "Analyst has unexpected access")
    run("docker", "exec", "prod-backend-meilisearch-1", "sh", "-ec", "test -s /meili_data/data.ms/VERSION")
    run("docker", "exec", "prod-backend-backend-1", "sh", "-ec",
        'test "$(id -u)" = 10001 && test -w "$UPLOAD_DIR" && test "$UPLOAD_DIR" = /app/uploads')
    return migrations("prod")


def public_smoke():
    for name in DOMAINS:
        for path in ("/", *API_PATHS):
            app_check(name, path)
        for path in ("/logs/", "/database/", "/healthz", "/docs/"):
            app_check(name, path, expected=404)
    return True


def boot(record):
    check_stack()
    require(read_env(ROOT / ".env")["BACKEND_TAG"] == record["sha"] and
            image_id(DOCKER + ":" + record["sha"]) == record["image"],
            "Review production release before boot")
    compose(ROOT, "up", "--no-build", "--pull", "never", "-d", "--wait", "--wait-timeout", "1500", timeout=1560)
    verify_data(record["image"])
    wait(api_ready, 90, "Production after boot")


def recent(folder, pattern, max_hours=26):
    return any(time.time() - f.stat().st_mtime < max_hours * 3600 and f.is_file() and not f.is_symlink()
               for f in folder.glob(pattern))


def backup():
    note("Testing independent backup, offline PostgreSQL restore and delivery")
    check_disk()
    unit("start", "project-prod-backup.service", timeout=10800)
    require(recent(DB_BACKUPS, "*.tgz.age.sent", 1) and recent(FILES, "*.tgz.age.sha256", 1), "Receipt missing")
    for path in (DB_BACKUPS, FILES):
        marker = max(path.glob("*.tgz.age.sha256"), key=lambda f: f.stat().st_mtime)
        archive = marker.with_suffix("")
        actual = run("sha256sum", archive.name, cwd=path)
        require(actual == marker.read_text().strip(), "Backup checksum failure")
        if path == DB_BACKUPS:
            require(Path(str(archive) + ".sent").read_text().strip() == actual.split()[0], "Delivery not verified")
            atomic(STATE / "receipt", actual + "\n")
    require(not list(DB_BACKUPS.glob("uploads-*")), "Upload archives mixed with database backups")
    note("Verified local database and uploads archives, isolated restore, remote database receipt")


def watch():
    issues = []
    try:
        check_disk()
        require(all(inspect("prod-backend-" + svc + "-1", "{{.State.Health.Status}}") == "healthy"
                    for svc in SERVICES), "Unhealthy container")
        public_smoke()
    except Exception:
        issues.append("check containers, storage and HTTPS")
    if not CERT.exists() or not ok("openssl", "x509", "-in", CERT, "-noout", "-checkend", "1814400"):
        issues.append("check TLS certificate and renewal")
    if (not recent(DB_BACKUPS, "*.tgz.age.sent") or not recent(FILES, "*.tgz.age.sha256")
            or not ok("systemctl", "is-active", "--quiet", "project-prod-backup.timer")
            or unit("show", "-p", "Result", "--value", "project-prod-backup.service") != "success"):
        issues.append("check backup and delivery")
    if shutil.disk_usage("/srv").free < 6 * 1024 ** 3:
        issues.append("less than 6 GiB free")
    require(alert("prod", issues), "Production checks failed")


def release(sha):
    check_stack()
    for name in DOMAINS:
        app_check(name, "/")
    src = Source("prod")
    sha = src.fetch(sha)
    env = read_env(ROOT / ".env")
    inputs = src.inputs(sha, env["TPU_OAUTH_CLIENT_ID"])
    with tempfile.TemporaryDirectory(dir=STATE) as scratch:
        work = Path(scratch)
        log = STATE / ("build-" + sha + ".log")
        image = backend(src, sha, work, log)
        outputs = web(src, sha, env["TPU_OAUTH_CLIENT_ID"], work, log, FRONT)
        releases = stage_static("prod", sha, outputs)
        api = src.get("cat-file", "blob", sha + ":contracts/openapi.yaml")
    backup()
    note("Starting production infrastructure with persistent bind mounts")
    check_disk()
    envfile(ROOT / ".env", {**env, "BACKEND_TAG": sha})
    compose(ROOT, "config", "--quiet")
    compose(ROOT, "up", "-d", "--pull", "never", "--no-build", "--wait", "--wait-timeout", "1500",
            *SERVICES[:-1], timeout=1560)
    note("Running production API and Flyway")
    compose(ROOT, "up", "-d", "--pull", "never", "--no-build", "--wait", "--wait-timeout", "210",
            "backend", timeout=260)
    compose(ROOT, "exec", "-T", "--user", "postgres", "postgres", "psql", "-Xqw", "-v", "ON_ERROR_STOP=1",
            "-U", "postgres", "-d", "mydb", "-f", "/docker-entrypoint-initdb.d/sql/reports.sql")
    history = verify_data(image)
    wait(api_ready, 120, "Production API")
    record = dict(sha=sha, inputs=inputs, image=image, migrations=history, releases=releases,
                  infra=INFRA, time=now(), https=True)
    with publish("prod", releases, api):
        wait(public_smoke, 35, "Production HTTPS")
        put_json(STATE / f"{record['time']}-{sha}.json", record)
        put_json(STATE / "release.json", record)
    note(f"Production API, storage, roles, HTTPS and {history['count']} migrations verified")


def entry(args):
    if args == ["watch", "backup-failed"]:
        alert("prod", ["backup or delivery failed; see project-prod-backup.service"])
        return
    if args == ["watch"]:
        watch()
        return
    require(args in (["boot"], ["backup"]) or
            (len(args) == 2 and args[0] == "release" and re.fullmatch("[0-9a-f]{40}", args[1])),
            "Expected boot, watch, backup or release FULL_SHA")
    with lock(secure(STATE, private=True) / "release.lock"):
        if args == ["backup"]:
            backup()
            return
        record = json.loads(secure(STATE / "release.json", private=True).read_text())
        require(re.fullmatch("[0-9a-f]{40}", record["sha"]), "Check the last approved production release")
        if args == ["boot"]:
            boot(record)
        else:
            release(args[1])
