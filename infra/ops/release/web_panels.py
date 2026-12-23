"""Versioned external HTTPS routes for an already enrolled dev host."""
import json
import os
from pathlib import Path

import access
import panel_ui
from common import (
    ACCESS,
    DEV,
    Stop,
    app_check,
    compose,
    inspect,
    read_env,
    require,
    secure,
    text,
)

CONFIG = Path("/etc/nginx/project-sso")
ACTIVE = f"include {CONFIG}/dev.conf;\n"


def configuration():
    import sys
    from zipfile import ZipFile

    prefix = "infra/access/nginx/"
    with ZipFile(sys.argv[0]) as package:
        files = {path.removeprefix(prefix): package.read(path).decode()
                 for path in package.namelist() if path.startswith(prefix)}
    files.update(panel_ui.assets())
    files[panel_ui.DB_FILE] = panel_ui.database()
    return files


def synced():
    """Check actual gateway settings in memory. Nothing about the credentials is logged."""
    require(os.geteuid() == 0, "Wrong gateway target")
    root = ACCESS
    name = "access-gateway-1"
    env = read_env(root / ".env", os.geteuid())
    try:
        running = dict(kv.split("=", 1) for kv in json.loads(inspect(name, "{{json .Config.Env}}")))
    except Stop:
        return False
    return all(env[k] and running.get("OAUTH2_PROXY_" + suffix) == env[k] for suffix, k in (
        ("COOKIE_SECRET", "COOKIE_SECRET"), ("CLIENT_ID", "OIDC_CLIENT_ID"), ("CLIENT_SECRET", "OIDC_CLIENT_SECRET")))


def verify():
    require(secure(access.ACTIVE).read_text() == ACTIVE and set(access.SITE_DIR.iterdir()) == {access.ACTIVE},
            "Unexpected active site")
    files = configuration()
    require({p.name for p in secure(CONFIG).iterdir()} == set(files), "Unexpected panel tree")
    for name, value in files.items():
        require(secure(CONFIG / name).read_bytes() == value.encode(), "Changed panel configuration: " + name)
    require(synced(), "Gateway environment drift")
    for name in ("tpu_source.py", "tpu_app.py", "user_settings.py", "tpu_bootstrap.py",
                 "panel_policy.py", "provision.py", "dev-access.yaml"):
        path = "authentik/" + name
        require(secure(ACCESS / path).read_text() == text("infra/access/" + path), "Check " + name)
    compose(ACCESS, "exec", "-T", "server", "python", "-m", "data.provision", "--check")
    import panel_sso
    panel_sso.verify()
    anonymous()
    return True


def anonymous():
    for path in ("/deploy/", "/deploy/actions", "/database/", "/logs/"):
        app_check(DEV, path, expected=302)
    for path in ("/deploy/user", "/deploy/assets/" + panel_ui.INDEX, "/deploy/ws/update"):
        app_check(DEV, path, expected=401)
    for path in ("/_auth_admin", "/_panel_start", "/_deploy_ui", "/_deploy_file/user", "/_sso_logout",
                 "/deploy/listener/", "/komodo", "/komodo/", "/komodo/actions", "/komodo/ws/update"):
        app_check(DEV, path, expected=404)
    return True
