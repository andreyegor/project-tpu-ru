"""Verify the private dev control plane; never accept arbitrary host commands."""
import http.client
import ipaddress
import json
import os
import re

import maintenance
from common import (
    DEV_STATE,
    IMAGES,
    KOMODO,
    atomic,
    note,
    ok,
    read_env,
    require,
    run,
    text,
    unit,
    wait,
)

SERVER = "project-dev-vm"
NAME = "dev-deploy"
CRON = "0 */5 * * * ?"
BRIDGE = "project-dev-komodo.path"
TIMER = "project-dev-deploy.timer"
IMGS = tuple(IMAGES)[3:6]
OPERATIONS = {NAME, *maintenance.NAMES}
HOST_KEY = "dev-host-operations"
HOST_FILE = "host-api.env"
ACCEPTING = "accepting"


def key(obj):
    value = obj.get("_id") or obj.get("id")
    if isinstance(value, dict):
        value = value.get("$oid")
    require(isinstance(value, str) and re.fullmatch(r"[a-f0-9]{24}", value), "Unknown Komodo ID format")
    return value


class Core:
    def __init__(self, root=KOMODO, port=9120):
        self.root = root
        self.port = port
        self.credential = None

    def call(self, path, **params):
        client = http.client.HTTPConnection("127.0.0.1", self.port, timeout=15)
        headers = {"Content-Type": "application/json"}
        if self.credential:
            headers.update({"X-Api-Key": self.credential["KEY"], "X-Api-Secret": self.credential["SECRET"]})
        try:
            client.request("POST", "/" + path, json.dumps(params), headers)
            response = client.getresponse()
            require(response.status == 200, f"Komodo {path} returned {response.status}")
            return json.loads(response.read())
        finally:
            client.close()

    def ready(self):
        return run("curl", "-qfsS", "--noproxy", "*", "--max-time", "4",
                   f"http://127.0.0.1:{self.port}/version").strip('"') == "2.4.0"

    def login(self):
        # Password rotation and a human's second factor must not break the host timer.
        self.credential = read_env(self.root / HOST_FILE, os.geteuid())
        require(set(self.credential) == {"KEY", "SECRET"} and all(self.credential.values()),
                "Check the protected Komodo host credential")
        self.check_key()
        return self

    def host_address(self):
        network = "komodo_default"
        raw = run("docker", "network", "inspect", "-f", "{{json .IPAM.Config}}", network)
        gateways = [ipaddress.ip_address(item["Gateway"]) for item in json.loads(raw) if item.get("Gateway")]
        require(len(gateways) == 1 and gateways[0].version == 4 and gateways[0].is_private
                and not gateways[0].is_loopback, "Review Komodo bridge gateway")
        return str(gateways[0]) + "/32"

    def check_key(self):
        keys = [v for v in self.call("read/ListApiKeys") if v["name"] == HOST_KEY]
        require(len(keys) == 1 and keys[0]["key"] == self.credential["KEY"] and keys[0]["enabled"]
                and keys[0]["cidr_whitelist"] == [self.host_address()], "Review host-only Komodo API access")

    def connected(self):
        # Both GetServerState and ListSystemProcesses can return cached data.
        # A targeted ListTerminals performs a fresh round trip to this agent.
        if self.call("read/GetServerState", server=SERVER).get("status") != "Ok":
            return False
        target = {"type": "Server", "params": {"server": SERVER}}
        return isinstance(self.call("read/ListTerminals", target=target, limit=1), list)

    def healthy(self, scheduled):
        require(self.ready() and self.connected(), "Komodo or Periphery unavailable")
        if not (self.root / "panel-operators.json").exists():
            require([s["name"] for s in self.call("read/ListServers")] == [SERVER]
                    and not self.call("read/ListOnboardingKeys"), "Check control plane registration")
        cfg = self.call("read/GetAction", action=NAME)["config"]
        require(cfg["schedule_enabled"] is scheduled and cfg["schedule"] == CRON and cfg["schedule_timezone"] == "UTC"
                and cfg["failure_alert"] and not cfg["webhook_enabled"] and not cfg["run_at_startup"]
                and cfg["file_contents"].strip() == text("deploy-action.ts").strip(), "Dev action configuration drift")
        self.ensure_maintenance()
        self.check_permissions()
        return True

    def ensure_maintenance(self):
        names = {a["name"] for a in self.call("read/ListActions", limit=0)}
        require(names.issubset(OPERATIONS) and NAME in names, "Unexpected Komodo actions")
        for name, cfg in maintenance.actions().items():
            require(name in names, "Missing manual Komodo maintenance operation")
            active = self.call("read/GetAction", action=name)["config"]
            require(all(active[k] == v or k == "file_contents" and active[k].strip() == v.strip()
                        for k, v in cfg.items()), "Manual Action configuration changed: " + name)
        require(not self.call("read/ListProcedures") and not self.call("read/ListResourceSyncs"),
                "Review potential indirect access to privileged Actions")

    def check_permissions(self):
        if (self.root / "panel-operators.json").exists():
            import panel_sso
            return panel_sso.check(self, panel_sso.file(self.root / panel_sso.OPERATORS))
        # This Core is dedicated to dev. Include service users, Everyone and
        # group-wide grants, even when the group currently has no members.
        users = self.call("read/ListUsers", service_users="Include")
        groups = self.call("read/ListUserGroups")
        require(any(u["enabled"] and u["admin"] for u in users), "No active Komodo administrator")
        for kind, entries in (("User", users), ("UserGroup", groups)):
            for obj in entries:
                if kind == "User" and obj["admin"]:
                    continue
                require(not any(obj.get(k) for k in ("super_admin", "create_server_permissions",
                                                     "create_build_permissions")) and
                        all(v == "None" for v in obj["all"].values()), "Review global Komodo privileges")
                rights = self.call("read/ListUserTargetPermissions", user_target={"type": kind, "id": key(obj)})
                require(all(v["level"] == "None" and not v["specific"] for v in rights),
                        "Review additional Komodo privileges")

    def action(self, enabled=False):
        settings = dict(run_at_startup=False, schedule_format="Cron", schedule=CRON,
                        schedule_enabled=enabled, schedule_timezone="UTC", schedule_alert=False,
                        failure_alert=True, webhook_enabled=False, file_contents=text("deploy-action.ts"))
        actions = self.call("read/ListActions")
        require(all(a["name"] in OPERATIONS for a in actions), "Unexpected Komodo actions")
        if not any(a["name"] == NAME for a in actions):
            require(not enabled, "Perform manual Komodo checks before enabling cron")
            self.call("write/CreateAction", name=NAME, config=settings)
        else:
            old = self.call("read/GetAction", action=NAME)
            require(old["config"]["file_contents"].strip() == settings["file_contents"].strip(),
                    "Review existing dev-deploy action source")
            if any(old["config"].get(k) != v for k, v in settings.items() if k != "file_contents"):
                self.call("write/UpdateAction", id=key(old), config=settings)
        cfg = self.call("read/GetAction", action=NAME)["config"]
        require(all(cfg[k] == v or (k == "file_contents" and cfg[k].strip() == v.strip())
                    for k, v in settings.items()), "Komodo schedule or action mismatch")

    def invoke(self):
        ident = key(self.call("execute/RunAction", action=NAME))

        def done():
            operation = self.call("read/GetUpdate", id=ident)
            if operation["status"] != "Complete":
                return False
            require(operation["success"], "Deployment Action failed")
            return True

        wait(done, 1990, "Komodo Action", 1)
        note(f"Komodo Action {NAME} {ident} succeeded")


def accepting(enabled, state=DEV_STATE):
    require((state == DEV_STATE) == (os.geteuid() == 0), "Unexpected scheduling target")
    path = state / "komodo-results" / ACCEPTING
    if enabled:
        atomic(path, "enabled\n")
    else:
        path.unlink(missing_ok=True)


def idle():
    return all(unit("show", "--property=ActiveState", "--value", service) in ("inactive", "failed")
               for service in ("project-dev-deploy.service", "project-dev-komodo.service"))


def stop_requests(core):
    accepting(False)
    if core is not None:
        try:
            core.action(False)
        except Exception:
            note("Check Core scheduling when available; manual and scheduled requests are blocked on this host")
    unit("disable", "--now", BRIDGE)
    wait(idle, 1980, "Active deployment")
    require(not list((DEV_STATE / "komodo-requests").glob("deploy.*")), "Check pending Komodo requests")


def fallback(core):
    stop_requests(core)
    unit("enable", "--now", TIMER)
    note("Fallback: systemd is the only enabled deployment scheduler")


def handoff(core):
    require(not ok("systemctl", "is-active", "--quiet", TIMER) and idle(), "Old deploy scheduler still active")
    require(not list((DEV_STATE / "komodo-requests").glob("deploy.*")), "Check pending Komodo requests")
    try:
        unit("enable", "--now", BRIDGE)
        accepting(True)
        core.invoke()
        wait(idle, 30, "Completed manual deployment")
        core.healthy(False)
        core.action(True)
        core.healthy(True)
        require(not ok("systemctl", "is-enabled", TIMER) and ok("systemctl", "is-active", "--quiet", BRIDGE),
                "Verify only one deploy scheduler is active")
    except Exception:
        fallback(core)
        raise
    note("Komodo owns dev scheduling: every five minutes UTC")
