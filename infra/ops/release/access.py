"""Independently versioned Authentik, OAuth2 Proxy and dev Nginx configuration."""
from pathlib import Path

import maintenance
import monitor
from common import DEV, ok, require

DOMAINS = (DEV, "adm." + DEV)
SITE_DIR = Path("/etc/nginx/sites-enabled")
ACTIVE = SITE_DIR / "project-dev"
CERTS = {DEV: DEV, "adm." + DEV: "adm." + DEV}
GATE_PORT = 4180


def ready(port):
    return ok("curl", "-qfsS", "--noproxy", "*", "-o", "/dev/null", "--max-time", "5",
              f"http://127.0.0.1:{port}/idp/-/health/ready/")


def gateway_ready(port=GATE_PORT):
    return ok("curl", "-qfsS", "--noproxy", "*", "--max-time", "5", f"http://127.0.0.1:{port}/ready")


def smoke():
    from common import API_PATHS, app_check
    require(gateway_ready() and ready(9000), "Dev gateway or Authentik unavailable")
    closed = maintenance.status() == "on"
    for domain in DOMAINS:
        for url in ("/", *API_PATHS):
            app_check(domain, url, monitor.PROBE)
        app_check(domain, "/api/sprints/current", expected=503 if closed else 401)
        app_check(domain, "/", expected=503 if closed else 302)
    return True
