"""Dev-only maintenance flag, reviewed manual Actions and TLS client trust."""
import os
import stat
import tomllib
from pathlib import Path

import monitor
from common import require, resource, run, secure, text

ROOT = Path("/var/lib/project-maintenance")
BASE = "infra/deploy/maintenance/"
NAMES = tuple("dev-maintenance-" + op for op in ("status", "on", "off"))
CA = "TPU dev maintenance CA"


def actions():
    result = {}
    for item in tomllib.loads(text(BASE + "actions.toml"))["action"]:
        name = item["name"]
        if name not in NAMES:
            continue
        cfg = item["config"]
        body = cfg["file_contents"]
        require(name not in result and all(cfg[k] is False for k in
                ("schedule_enabled", "webhook_enabled", "run_at_startup")) and
                body.count('server: "project-dev-vm"') == 1 and "prod" not in body and
                f'command: "sh {ROOT}/maintenance.sh dev {name[4:]}"' in body,
                "Review changes to Komodo maintenance operations")
        result[name] = {**cfg, "failure_alert": True}
    require(set(result) == set(NAMES), "Missing manual dev operations")
    return result


def status(root=ROOT):
    owner = os.geteuid()
    require(stat.S_IMODE(secure(root, owner).stat().st_mode) == 0o711 and
            secure(root / "environment", owner, True).read_text() == "dev\n" and
            secure(root / "maintenance.sh", owner, True).read_bytes() == resource(BASE + "maintenance.sh"),
            "Invalid maintenance configuration")
    markers = [n for n in ("on", "off") if os.path.lexists(root / n)]
    require(len(markers) == 1 and secure(root / markers[0], owner).is_file(),
            "Missing or ambiguous maintenance flag")
    return markers[0]


def check_ca(pem):
    require(pem.count(b"-----BEGIN ") == 1 and pem.startswith(b"-----BEGIN CERTIFICATE-----\n") and
            pem.endswith(b"-----END CERTIFICATE-----\n") and len(pem) < 4096, "Invalid public maintenance CA")
    flags = run("openssl", "x509", "-noout", "-subject", "-issuer", "-nameopt", "RFC2253",
                "-ext", "basicConstraints", "-checkend", "7776000", data=pem)
    require("subject=CN=" + CA + "\n" in flags and "issuer=CN=" + CA + "\n" in flags and
            "CA:TRUE, pathlen:0" in flags, "Review maintenance trust anchor")


def trust():
    root = secure(monitor.ROOT, private=True)
    preview = secure(root / "admin-ca.pem", private=True).read_bytes()
    check_ca(preview)
    probe = secure(root / "ca.crt").read_bytes()
    require(probe != preview and secure(root / "client-ca.pem", private=True).read_bytes() == probe + preview,
            "Check monitoring and maintenance client authorities")
    run("openssl", "verify", "-check_ss_sig", "-CAfile", root / "admin-ca.pem", root / "admin-ca.pem")
