"""Independent dev checks, backups and the small set of privileged host operations."""
import json
import os
import shutil
import time
from pathlib import Path

import access
import dev_app as app
import dev_backup as backup
import dev_release as release
import host
import komodo
import maintenance
import monitor
from common import (
    ACCESS,
    DEV_STATE,
    IMAGES,
    KOMODO,
    SERVICE,
    atomic,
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
    text,
    unit,
    wait,
)

COMMAND = SERVICE / "project-dev-ops"
DEPLOY = SERVICE / "project-dev-deploy"
ALERT = Path("/run/project-dev-alert")
SUMMARY = Path("/run/project-dev-summary.json")
SCHEDULE = DEV_STATE / "scheduler"
BACKUPS = {"dev": "03:17", "access": "03:37", "komodo": "03:57"}
WATCH = "project-dev-watch"
ROTATE = "project-dev-monitor"
TIMER = "project-dev-deploy"
LEGACY_BACKUP = "project-dev-postgres-backup"
INDEPENDENT = [f"project-{k}-backup.timer" for k in BACKUPS] + [ROTATE + ".timer", WATCH + ".timer"]


def definitions():
    files = {}
    def service(stem, title, cmd, timeout=120, fail=None):
        extra = f"OnFailure={fail}.service\n" if fail else ""
        files[stem + ".service"] = f"""[Unit]
Description={title}
After=docker.service nginx.service network-online.target
Wants=docker.service network-online.target
{extra}
[Service]
Type=oneshot
UMask=0077
ExecStart={cmd}
TimeoutStartSec={timeout}
"""
    def scheduled(stem, title, cmd, calendar, timeout, error):
        service(stem + "-failure", "Report failure: " + title, f"{COMMAND} failure {error}")
        service(stem, title, cmd, timeout, stem + "-failure")
        files[stem + ".timer"] = f"""[Unit]
Description={title}

[Timer]
OnCalendar=*-*-* {calendar} UTC
AccuracySec=3s
Persistent=true

[Install]
WantedBy=timers.target
"""
    scheduled(TIMER, "Deploy the current approved dev application", DEPLOY, "*:0/5:00", 1800, "deploy")
    scheduled(WATCH, "Verify dev HTTPS, identities, releases, timers and backups",
              f"{COMMAND} watch", "*:2/5:00", 200, "watch")
    scheduled(ROTATE, "Renew the restricted dev mTLS probe", f"{COMMAND} rotate", "01:40:00", 2360, "monitor")
    for kind, at in BACKUPS.items():
        scheduled("project-" + kind + "-backup", "Verify and encrypt the " + kind + " backup",
                  f"{COMMAND} backup {kind}", at + ":00", 4200, kind)
    return files


def active(name):
    return ok("systemctl", "is-active", "--quiet", name)


def success(name):
    return unit("show", "-p", "Result", "--value", name + ".service") == "success"


def status():
    record = release.read("release.json")
    data = dict(sha=record["sha"], image=record["image"], migrations=record["migrations"]["count"],
                assets={k: Path(v).name for k, v in record["releases"].items()},
                released=record["time"], checked=now(), maintenance=maintenance.status(),
                renewal_checked=(release.STATE / "renewal-verified").is_file(),
                scheduler=secure(SCHEDULE, private=True).read_text().strip(),
                paused=(release.STATE / "paused").exists(), pending=(release.STATE / "pending.json").exists(),
                backups={k: json.loads(secure(p / "latest.json", private=True).read_text())["verified"]
                         for k, p in backup.DEST.items()})
    put_json(SUMMARY, data, mode=0o644)
    return data


def failure(kind):
    require(kind in ("deploy", "watch", "monitor", *BACKUPS), "Unknown failure signal")
    if kind == "deploy":
        atomic(release.STATE / "last-error", now() + "\n")
    if kind != "watch" or not ALERT.exists():
        host.alert("dev", ["check " + kind + " service in the journal"])


CONTROL = {
    "access": {"server": (1, 9000), "worker": (1, None), "postgres": (0, None), "gateway": (2, 4180)},
    "komodo": {"core": (4, 9120), "mongo": (3, None), "periphery": (5, None)},
}


def control_project(kind):
    require(kind in CONTROL and os.geteuid() == 0, "Wrong control project")
    project = kind
    names = set(run("docker", "ps", "-a", "--filter", "label=com.docker.compose.project=" + project,
                    "--format", "{{.Names}}").splitlines())
    require(names == {f"{project}-{svc}-1" for svc in CONTROL[kind]}, "Check container set: " + project)
    for svc, (idx, port) in CONTROL[kind].items():
        name = f"{project}-{svc}-1"
        state = inspect(name, '{{.State.Status}} {{.Image}} {{.HostConfig.NetworkMode}} {{.HostConfig.Privileged}} '
                        '{{with index .State "Health"}}{{.Status}}{{else}}none{{end}}').split()
        require(state[:4] == ["running", pin(tuple(IMAGES)[idx]), project + "_default", "false"]
                and state[4] in ("healthy", "none"), "Check image, network or health: " + name)
        actual = json.loads(inspect(name, "{{json .HostConfig.PortBindings}}")) or {}
        expected = {f"{port}/tcp": [{"HostIp": "127.0.0.1", "HostPort": str(port)}]} if port else {}
        require(actual == expected, "Unexpected listening address: " + name)
        mounts = json.loads(inspect(name, "{{json .Mounts}}")) or []
        socket = [m["Destination"] for m in mounts if m["Source"] in ("/var/run/docker.sock", "/run/docker.sock")]
        require(socket == (["/var/run/docker.sock"] if svc == "periphery" else []),
                "Control socket mismatch")
        if svc == "periphery":
            for target, rw in ((str(maintenance.ROOT), True), ("/dev-deploy-requests", True),
                               ("/dev-deploy-results", False)):
                require(len([m for m in mounts if m["Destination"] == target and m["Type"] == "bind"
                             and m["RW"] is rw]) == 1, "Periphery mount mismatch")
    return True


def health_access():
    import web_panels
    web_panels.verify()
    require(secure(ACCESS / "compose.yml").read_text() == text("infra/access/compose.yml") and
            secure(KOMODO / "compose.yml").read_text() == text("infra/deploy/compose.yml"),
            "Control configuration mismatch")
    require(not read_env(KOMODO / ".env").get("PERIPHERY_ONBOARDING_KEY"), "Registration key still present")
    require(access.gateway_ready() and access.ready(9000), "Identity service not ready")
    for kind in CONTROL:
        control_project(kind)
    maintenance.trust()
    maintenance.status()
    return True


def certificates():
    require(active("certbot.timer") and success("certbot"), "Certbot timer")
    for directory_ in access.CERTS.values():
        run("openssl", "x509", "-in", Path("/etc/letsencrypt/live") / directory_ / "fullchain.pem",
            "-noout", "-checkend", "1814400")
    run("openssl", "x509", "-in", monitor.PROBE[0], "-noout", "-checkend", "86400")
    run("openssl", "verify", "-purpose", "sslclient", "-CAfile", monitor.ROOT / "ca.crt", monitor.PROBE[0])
    return True


def scheduler():
    mode = secure(SCHEDULE, private=True).read_text().strip()
    require(mode in ("komodo", "systemd", "paused"), "Unknown deployment scheduler")
    require(active(komodo.TIMER) == (mode == "systemd") and active(komodo.BRIDGE) == (mode == "komodo")
            and (DEV_STATE / "komodo-results" / komodo.ACCEPTING).is_file() == (mode == "komodo")
            and (release.STATE / "paused").exists() == (mode == "paused"),
            "Check deployment scheduler and host request state")
    require(not active(LEGACY_BACKUP + ".timer") and all(active(svc) for svc in INDEPENDENT),
            "Missing independent timer")
    komodo.Core().login().healthy(mode == "komodo")
    return True


def watch():
    issues = []
    def check(message, fn):
        try:
            if not fn():
                issues.append(message)
        except Exception:
            issues.append(message)
    check("check HTTPS, protected API or static releases", access.smoke)
    check("check identity, proxy or controller containers", health_access)
    check("check certificate expiry, probe or Certbot", certificates)
    check("check Komodo, Periphery and active timers", scheduler)
    check("check mTLS rotation", lambda: success(ROTATE))
    check("less than 5 GiB free on dev", lambda: shutil.disk_usage(DEV_STATE).free > 5 * 1024**3)
    for kind in BACKUPS:
        check("missing or failed " + kind + " backup",
              lambda: success("project-" + kind + "-backup") and backup.fresh(kind))
    if not (release.STATE / "paused").exists():
        check("check deployment failure", lambda: not (release.STATE / "last-error").exists() and success(TIMER))
        if komodo.idle():
            for filename in ("last-fetch", "last-success"):
                check("stale deployment " + filename,
                      lambda: -30 < time.time() - secure(release.STATE / filename, private=True).stat().st_mtime < 960)
            check("check application containers or migration history",
                  lambda: release.verified(release.read("release.json"), app.validate(), full=False))
    check("interrupted deployment", lambda: not (release.STATE / "pending.json").exists() or not komodo.idle())
    check("cannot read release receipts", status)
    require(host.alert("dev", issues), "Review dev health alerts")
    note("Verified deployment, gateway, controller, timers, certificates and backup freshness")


def backup_job(kind):
    require(kind in BACKUPS, "Unknown dev backup")
    if kind == "dev":
        with lock(release.LOCK, blocking=True):
            app.validate()
            app.history()
            backup.snapshot(kind)
    else:
        backup.snapshot(kind)
    backup.fresh(kind, full=True)


def schedule(core):
    atomic(SCHEDULE, "systemd\n")
    try:
        komodo.handoff(core)
    except Exception:
        note("Check scheduler and systemd fallback before retrying the handoff")
        raise
    atomic(SCHEDULE, "komodo\n")
    require(not (release.STATE / "last-error").exists() and success(TIMER), "Manual deployment did not recover")


def mode(action):
    require(action in ("pause", "resume", "systemd", "komodo"), "Unknown schedule command")
    with lock(DEV_STATE / "scheduler.lock"):
        if action in ("systemd", "pause"):
            try:
                core = komodo.Core().login()
            except Exception:
                core = None
            if action == "systemd":
                require(not (release.STATE / "paused").exists() and not (release.STATE / "pending.json").exists(),
                        "Review paused or interrupted release before enabling systemd")
                komodo.fallback(core)
                atomic(SCHEDULE, "systemd\n")
            else:
                unit("disable", "--now", komodo.TIMER)
                komodo.stop_requests(core)
                with lock(release.LOCK, blocking=True):
                    atomic(release.STATE / "paused", "paused by operator\n")
                    atomic(SCHEDULE, "paused\n")
        else:
            core = komodo.Core().login()
            core.action(False)
            unit("disable", "--now", komodo.TIMER)
            wait(komodo.idle, 1980, "Current release")
            with lock(release.LOCK):
                require(not (release.STATE / "pending.json").exists(), "Interrupted release requires review")
                release.verified(release.read("release.json"), app.validate())
                (release.STATE / "paused").unlink(missing_ok=True)
            schedule(core)
