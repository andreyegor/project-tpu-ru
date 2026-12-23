"""Read-only adapters for Core.healthy / Core.check_permissions after enrollment."""
import re


def require(value):
    if not value:
        raise RuntimeError("Review dev terminal identity or permissions")


def check_servers(core, key, server_id):
    servers = core.call("read/ListServers", limit=0)
    require(sorted(s["name"] for s in servers) == ["dev-terminal", "project-dev-vm"])
    require(key(next(s for s in servers if s["name"] == "dev-terminal")) == server_id)
    for server in servers:
        resource = core.call("read/GetServer", server=key(server))
        require(resource["base_permission"] in ("None", {"level": "None", "specific": []}))
    require(not core.call("read/ListOnboardingKeys"))
    require(core.call("read/GetServerState", server=server_id)["status"] == "Ok")
    target = {"type": "Server", "params": {"server": server_id}}
    require(isinstance(core.call("read/ListTerminals", target=target, limit=1), list))


def expected_grants(host_id, actions, terminal_id=None):
    require(set(actions) == {"dev-deploy", "dev-maintenance-on", "dev-maintenance-off", "dev-maintenance-status"})
    grants = {("Action", x): ("Execute", []) for x in actions.values()}
    require(len(grants) == 4)
    grants[("Server", host_id)] = ("Read", [])
    if terminal_id:
        require(host_id != terminal_id)
        grants[("Server", terminal_id)] = ("Read", ["Terminal"])
    return grants


def check_permissions(core, key, sso_ids, terminal_ids, server_id, admin_id):
    sso_ids, terminal_ids = set(sso_ids), set(terminal_ids)
    require(terminal_ids <= sso_ids and admin_id not in sso_ids)
    require(server_id is not None or not terminal_ids)
    for value in (*sso_ids, admin_id, *([server_id] if server_id is not None else [])):
        require(re.fullmatch("[0-9a-f]{24}", value))
    host = key(core.call("read/GetServer", server="project-dev-vm"))
    actions = {a["name"]: key(a) for a in core.call("read/ListActions", limit=0)}
    users = core.call("read/ListUsers", service_users="Include")
    groups = core.call("read/ListUserGroups")
    require([key(u) for u in users if u["admin"]] == [admin_id])
    require({admin_id, *sso_ids} <= {key(u) for u in users if u["enabled"]})
    for kind, entries in (("User", users), ("UserGroup", groups)):
        for entry in entries:
            uid = key(entry)
            if kind == "User" and uid == admin_id:
                continue
            require(not any(entry.get(k) for k in ("super_admin", "create_server_permissions",
                                                    "create_build_permissions")))
            require(all(v == "None" for v in entry["all"].values()))
            target = {"type": kind, "id": uid}
            rights = core.call("read/ListUserTargetPermissions", user_target=target)
            active = [v for v in rights if v["level"] != "None" or v["specific"]]
            if kind == "User" and uid in sso_ids:
                require(entry["config"]["type"] == "Local")
                expected = expected_grants(host, actions, server_id if uid in terminal_ids else None)
                require(len(active) == len(expected))
                for row in active:
                    res = row["resource_target"]
                    require(row["user_target"] == target and expected.pop((res["type"], res["id"]), None)
                            == (row["level"], row["specific"]))
            else:
                require(not active)
