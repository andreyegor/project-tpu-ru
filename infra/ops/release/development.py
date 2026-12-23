"""Dev-only operator commands. All privileged operations run from the approved root-owned zipapp."""
import json

import access
import dev_release as release
import dev_services as services
import monitor
from common import DEV_STATE, Stop, atomic, lock, note, now, require, run


def renew_check():
    require(services.active("certbot.timer") and not services.active("certbot.service"), "Certbot busy")
    run("nginx", "-t")
    for name in access.CERTS.values():
        run("/opt/certbot/bin/certbot", "renew", "--cert-name", name, "--no-random-sleep-on-renew", "--dry-run",
            "--non-interactive", timeout=360)
    run("nginx", "-t")
    services.certificates()
    services.health_access()
    access.smoke()
    atomic(release.STATE / "renewal-verified", now() + "\n")
    note("Verified Certbot renewals and dev policy after temporary ACME changes")


def entry(args):
    if args == ["sso-refresh"]:
        import panel_sso
        return panel_sso.refresh()
    if args and args[0] not in ("failure", "backup", "status"):
        require(not (DEV_STATE / "sso-update.pending").exists(), "Recover the SSO transaction first")
    if args == ["render"]:
        import tempfile
        from pathlib import Path

        import web_panels
        from common import directory, resource, secure

        root = Path(tempfile.mkdtemp(prefix="review-", dir=secure(DEV_STATE, private=True)))
        for folder, files in (("nginx", web_panels.configuration()), ("systemd", services.definitions())):
            output = directory(root / folder)
            for name, content in files.items():
                atomic(output / name, content, 0o644)
        atomic(root / "project-dev-panel-sso", resource("sso/broker"), 0o755)
        print(root)
    elif args == ["status"]:
        print(json.dumps(services.status(), indent=2, sort_keys=True))
    elif args == ["watch"]:
        services.watch()
    elif args == ["rotate"]:
        with lock(release.LOCK, blocking=True):
            monitor.prepare()
            access.smoke()
    elif args == ["test-renewal"]:
        with lock(release.LOCK):
            renew_check()
    elif len(args) == 2 and args[0] == "failure":
        services.failure(args[1])
    elif len(args) == 2 and args[0] == "backup":
        services.backup_job(args[1])
    elif len(args) == 1 and args[0] in ("pause", "resume", "komodo", "systemd"):
        services.mode(args[0])
        services.status()
    elif args in (["deploy"], ["hard-deploy"]):
        with lock(release.LOCK):
            release.deploy(hard=args == ["hard-deploy"])
            services.status()
    elif args in (["rollback"], ["recover"]):
        services.mode("pause")
        with lock(release.LOCK):
            (release.rollback if args[0] == "rollback" else release.recover)()
            services.status()
    elif len(args) == 2 and args[0] in ("restart", "recreate"):
        with lock(release.LOCK):
            release.service_action(*args)
    else:
        raise Stop("Unknown dev operation")
