"""Build, publish and, when the database is compatible, roll back a dev release."""
import json
import os
import re
import secrets
import shutil
import tempfile
from pathlib import Path

import access
import build
import dev_app as app
import dev_backup
import host
from common import (
    DEV_DIR,
    DEV_STATE,
    DOCKER,
    INFRA,
    api_ready,
    atomic,
    compose,
    digest,
    directory,
    envfile,
    image_id,
    inspect,
    note,
    now,
    put_json,
    require,
    run,
    secure,
    wait,
)

STATE = DEV_STATE / "releases-v2"
LOCK = Path("/run/project-dev-deploy.lock")
ROOT = DEV_DIR
MIGRATIONS = "apps/backend/src/main/resources/db/migration"


def read(filename):
    return json.loads(secure(STATE / filename, os.geteuid(), True).read_text())


def tag(ident):
    require(re.fullmatch(r"[0-9]{8}T[0-9]{6}Z-[a-f0-9]{12}-[a-f0-9]{8}", ident), "Invalid release ID")
    return "project-dev-history:" + ident.lower()


def artifacts(paths):
    root = host.webroot("dev")
    require(set(paths) == set(build.FRONT), "Incomplete frontend release")
    result = {}
    for name, path in paths.items():
        folder = secure(Path(path), os.geteuid())
        require(folder.parent == root / name / "releases" and (folder / "index.html").is_file(),
                "Invalid frontend target")
        manifest = {}
        for item in sorted(folder.rglob("*")):
            secure(item, os.geteuid())
            if item.is_file():
                manifest[item.relative_to(folder).as_posix()] = digest(item.read_bytes())
        require("index.html" in manifest and any(k.startswith("assets/") and k.endswith(".js") for k in manifest),
                "Missing production assets")
        result[name] = digest(json.dumps(manifest, sort_keys=True))
    return result


def migrations(source, revision):
    rows = source.git("ls-tree", "-r", revision + ":" + MIGRATIONS).splitlines()
    ordered = {}
    for row in rows:
        match = re.fullmatch(r"100644 blob ([a-f0-9]{40})\tV([1-9][0-9]*)__([A-Za-z0-9_]+)\.sql", row)
        require(match and int(match[2]) not in ordered, "Unexpected migration file or duplicate version")
        ordered[int(match[2])] = row
    require(set(ordered) == set(range(1, len(ordered) + 1)) and len(ordered) >= 14,
            "Non-contiguous Flyway versions")
    return [ordered[n] for n in sorted(ordered)]


def changes(old, inputs, hard=False):
    previous = old.get("inputs", {})
    return [key for key in (*build.FRONT, "backend") if hard or previous.get(key) != inputs[key]]


def prepare(source, sha, env, old, hard=False):
    require(re.fullmatch("[a-f0-9]{40}", sha), "Invalid dev revision")
    inputs = source.inputs(sha, env["TPU_OAUTH_CLIENT_ID"])
    schema = migrations(source, sha)
    require(schema[:len(old["schema"])] == old["schema"], "Existing Flyway migrations were changed")
    files = changes(old, inputs, hard)
    if not hard and sha == old["sha"] and not files:
        require(inputs == old["inputs"], "Unchanged revision has different inputs")
        return None
    require(shutil.disk_usage(STATE).free > 5 * 1024**3, "Insufficient space for a release")
    ident = now() + "-" + sha[:12] + "-" + secrets.token_hex(4)
    log = STATE / ("build-" + ident + ".log")
    contract = source.get("cat-file", "blob", sha + ":contracts/openapi.yaml")
    require(contract.startswith(b"openapi:") and 1000 < len(contract) < 4000000, "Invalid OpenAPI")
    with tempfile.TemporaryDirectory(dir=STATE) as scratch:
        work = Path(scratch)
        image = old.get("image")
        backend_tag = env["BACKEND_TAG"]
        if "backend" in files:
            backend_tag = "dev-" + sha
            image = build.backend(source, sha, work, log, hard, "project-dev-candidate:" + ident.lower())
            label = run("docker", "image", "inspect", "-f", '{{index .Config.Labels "org.opencontainers.image.revision"}}', image)
            require(label == sha, "Wrong API image revision")
        targets = [k for k in build.FRONT if k in files]
        paths = dict(old.get("releases", {}))
        if targets:
            output = build.web(source, sha, env["TPU_OAUTH_CLIENT_ID"], work, log, targets, hard)
            paths.update(host.stage_static("dev", sha, output))
    require(re.fullmatch("sha256:[a-f0-9]{64}", image) and image_id(image) == image, "Lost API image")
    run("docker", "image", "tag", image, tag(ident))
    require(image_id(tag(ident)) == image, "Cannot preserve immutable API image")
    record = dict(id=ident, sha=sha, infra=INFRA, inputs=inputs, config=app.fingerprint(env), image=image,
                  backend_tag=backend_tag, releases=paths, assets=artifacts(paths), schema=schema,
                  contract=digest(contract), changes=files, hard=hard, previous=old.get("id"),
                  images=app.verify_images())
    directory(STATE / "history")
    atomic(STATE / "history" / (ident + ".yaml"), contract)
    put_json(STATE / ("prepared-" + ident + ".json"), record)
    note("Staged " + sha + "; rebuilt: " + (", ".join(files) or "none"))
    return record


def verify_bundle(record, env):
    require(image_id(tag(record["id"])) == record["image"] and re.fullmatch("dev-[a-f0-9]{40}", record["backend_tag"]),
            "Missing or changed release image")
    require(record["config"] == app.fingerprint(env) and record["images"] == app.verify_images()
            and record["infra"] == INFRA, "Credentials, service images or infrastructure changed")
    require(artifacts(record["releases"]) == record["assets"], "Published frontend files changed")
    spec = secure(STATE / "history" / (record["id"] + ".yaml"), os.geteuid(), True).read_bytes()
    require(digest(spec) == record["contract"], "Archived OpenAPI mismatch")
    return spec


def verified(record, env, full=True):
    require(env["BACKEND_TAG"] == record["backend_tag"], "Active backend tag differs from the release record")
    spec = verify_bundle(record, env)
    require(host.current("dev") == record["releases"] and
            secure(host.webroot("dev") / "dev-backend/openapi.yaml", os.geteuid()).read_bytes() == spec,
            "Active frontend or OpenAPI drift")
    ids = app.live(record["image"], env, deep=full)
    history = app.history()
    require(history == record["migrations"] and history["count"] == len(record["schema"]), "Schema drift")
    access.smoke()
    return ids


def compatible(previous, next_, env):
    require(previous and previous["inputs"]["migrations"] == next_["inputs"]["migrations"]
            and previous["schema"] == next_["schema"] and previous["config"] == next_["config"]
            and app.history() == previous["migrations"], "Rollback requires unchanged schema, history and configuration")
    return verify_bundle(previous, env)


def use_api(record, env):
    name = DOCKER + ":" + record["backend_tag"]
    run("docker", "image", "tag", record["image"], name)
    require(image_id(name) == record["image"], "Backend image changed during activation")
    envfile(ROOT / ".env", {**env, "BACKEND_TAG": record["backend_tag"]})
    return app.validate(ROOT)


def restore(previous, failed, env):
    spec = compatible(previous, failed, env)
    env = use_api(previous, env)
    app.up("backend", recreate=True, root=ROOT)
    wait(api_ready, 170, "Restored API")
    with host.publish("dev", previous["releases"], spec):
        verified(previous, env)
    note("Restored compatible dev release " + previous["sha"] + "; deployment remains failed")


def activate(record, old, env):
    spec = verify_bundle(record, env)
    before = app.history()
    require(before == old["migrations"], "Flyway history changed during build")
    if record["inputs"]["migrations"] != old["inputs"]["migrations"]:
        dev_backup.snapshot("dev")
    pending = STATE / "pending.json"
    require(not pending.exists(), "Interrupted deployment; recovery required")
    put_json(pending, record)
    changed = "backend" in record["changes"]
    try:
        if changed:
            env = use_api(record, env)
            app.up("backend", recreate=True, root=ROOT)
            wait(api_ready, 170, "Backend Flyway, sprint, catalog and search")
        history = app.history()
        require(history["count"] == len(record["schema"]) and
                (history == before or len(record["schema"]) > before["count"]), "Unexpected Flyway result")
        record.update(migrations=history)
        with host.publish("dev", record["releases"], spec):
            ids = verified(record, env)
            record.update(time=now(), containers=ids, checks="api,search,panels,flyway,assets,https,anonymous")
            put_json(STATE / "history" / (record["id"] + ".json"), record)
            put_json(STATE / "release.json", record)
    except BaseException:
        # Stop a broken migration from entering a restart loop. Never drop a database here.
        if changed:
            compose(ROOT, "stop", "-t", "20", "backend", check=False)
            restore(old, record, app.validate(ROOT))
        else:
            verified(old, env)
        pending.unlink()
        raise
    pending.unlink()
    note(f"Published dev {record['sha']} API {record['image']}; {history['count']} migrations verified")
    return record


def completed(record):
    atomic(STATE / "last-success", record["sha"] + "\n")
    (STATE / "last-error").unlink(missing_ok=True)


def deploy(hard=False):
    require(not (STATE / "pending.json").exists(), "Unresolved release transaction")
    require(not (STATE / "paused").exists(), "Releases paused after manual rollback")
    old = read("release.json")
    env = app.validate(ROOT)
    verified(old, env)
    source = build.Source("dev")
    sha = source.fetch(old["sha"] if hard else None)
    atomic(STATE / "last-fetch", sha + "\n")
    candidate = prepare(source, sha, env, old, hard)
    if candidate is None:
        note("Dev current: " + sha + "; verified without rebuilding or recreating")
        completed(old)
        return
    require(app.validate(ROOT) == env and host.current("dev") == old["releases"], "State changed during build")
    completed(activate(candidate, old, env))


def rollback():
    require(not (STATE / "pending.json").exists(), "Resolve the interrupted release first")
    current = read("release.json")
    require(current.get("previous"), "No previous managed release")
    tag(current["previous"])
    prior = read("history/" + current["previous"] + ".json")
    env = app.validate(ROOT)
    compatible(prior, current, env)
    atomic(STATE / "paused", "manual rollback\n")
    put_json(STATE / "pending.json", {**current, "rollback_to": prior["id"]})
    restore(prior, current, env)
    put_json(STATE / "release.json", prior)
    (STATE / "pending.json").unlink()
    note("Rollback verified. Automatic deployment paused until an explicit resume.")


def recover():
    pending = read("pending.json")
    active = read("release.json")
    env = app.validate(ROOT)
    if "rollback_to" in pending:
        target = pending["rollback_to"]
        tag(target)
        require(pending["previous"] == target and active["id"] in (pending["id"], target),
                "Unknown rollback target")
        if active["id"] == target:
            verified(active, env)
        else:
            prior = read("history/" + target + ".json")
            require(prior["id"] == target, "Rollback receipt mismatch")
            restore(prior, active, env)
            put_json(STATE / "release.json", prior)
    elif pending["id"] == active["id"]:
        verified(active, env)
    else:
        require(pending["previous"] == active["id"], "Interrupted release is not a successor")
        restore(active, pending, env)
    atomic(STATE / "paused", "review interrupted release\n")
    (STATE / "pending.json").unlink()
    note("Interrupted release reconciled and verified. Review it before resuming deployment.")


def service_action(action, service):
    require(action in ("restart", "recreate") and service in app.SERVICES, "Unknown application operation")
    require(not (STATE / "pending.json").exists(), "Unresolved release transaction")
    record = read("release.json")
    env = app.validate(ROOT)
    verify_bundle(record, env)
    require(image_id(DOCKER + ":" + env["BACKEND_TAG"]) == record["image"] and
            inspect(app.container(service), "{{.Image}}") == (record["images"] | {"backend": record["image"]})[service],
            "Service image drift")
    app.validate_volumes()
    if action == "restart":
        compose(ROOT, "restart", "--no-deps", service)
    else:
        app.up(service, recreate=True, root=ROOT)
    wait(lambda: verified(record, env), 480, "Dev verification after " + action, interval=4)
    note("Verified " + action + ": " + service)
