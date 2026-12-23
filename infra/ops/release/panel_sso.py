"""Dev-only local panel credentials, per-person Core grants and private socket checks."""
import hmac
import http.client
import json
import os
import re
import socket
import stat
import time
from pathlib import Path

import common as c
import komodo
from terminal import policy

ROOT = Path("/etc/project-dev-sso")
SOCKET = Path("/run/project-dev-sso.sock")
BINARY = Path("/usr/local/libexec/project-dev-panel-sso")
SERVICE = "project-dev-sso.service"
LISTENER = "project-dev-sso.socket"
REFRESH = "project-dev-sso-refresh.service"
REFRESH_TIMER = "project-dev-sso-refresh.timer"
UNITS = (SERVICE, LISTENER, REFRESH, REFRESH_TIMER)
LIVE = Path("/run/project-dev-sso.live")
DEVELOPERS_LIVE = Path(str(LIVE) + ".developers")
TERMINAL_LIVE = Path(str(LIVE) + ".terminal")
OPERATORS = "panel-operators.json"
PASSWORD = "dozzle-sso.json"


def valid(uid):
    return isinstance(uid, str) and re.fullmatch("[1-9][0-9]{0,9}", uid) and int(uid) <= 2147483647


def eligible():
    """Keep operator grants separate from the two developer panels."""
    c.require(os.geteuid() == 0, "Unexpected administrator directory")
    name = "access-postgres-1"
    rows = c.run("docker", "exec", "-i", name, "psql", "-XqAtw", "-U", "authentik", "-d", "authentik",
                 "-v", "ON_ERROR_STOP=1", data="""
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
-- Require the original admission and the current-session TOTP rule, enabled
-- and bound in ALL mode. A cached cookie alone must not survive policy drift.
SELECT 'policy-ok' FROM authentik_core_application app
JOIN authentik_policies_policybindingmodel model ON model.pbm_uuid=app.policybindingmodel_ptr_id
JOIN authentik_policies_policybinding b ON b.target_id=model.pbm_uuid
JOIN authentik_policies_policy policy ON policy.policy_uuid=b.policy_id
JOIN authentik_policies_expression_expressionpolicy exp ON exp.policy_ptr_id=b.policy_id
WHERE app.slug='tpu-dev-access' AND model.policy_engine_mode='all'
AND b.enabled AND NOT b.negate AND NOT b.failure_result AND NOT b.dry_run AND b.expires IS NULL
AND (SELECT count(*) FROM authentik_policies_policybinding WHERE target_id=model.pbm_uuid)=2
AND (b."order",policy.name,encode(sha256(convert_to(exp.expression,'UTF8')),'hex')) IN (
  (0,'tpu-dev-admission','792cedfad9b3cbd12867ffe9f8fbf303aed2a00aaa706a9f358fe646899fa0e3'),
  (10,'tpu-dev-admin-login-totp','42aca10e1141b32b743ebe8472926bfefc15d58d90081129cb659853c26e1e50'))
GROUP BY model.pbm_uuid HAVING count(DISTINCT b."order")=2;
SELECT g.name || ':' || c.identifier FROM authentik_core_user u
JOIN authentik_core_user_groups m ON u.id=m.user_id
JOIN authentik_core_group g ON g.group_uuid=m.group_id
JOIN authentik_core_usersourceconnection c ON u.id=c.user_id
JOIN authentik_core_source s ON c.source_id=s.policybindingmodel_ptr_id
JOIN authentik_sources_oauth_oauthsource o ON o.source_ptr_id=c.source_id
WHERE g.name IN ('tpu-dev-admins', 'tpu-dev-developers') AND NOT g.is_superuser AND u.is_active
AND s.slug='tpu' AND s.enabled AND s.user_matching_mode='identifier'
AND o.provider_type='tpu_project' AND o.pkce='S256'
AND u.username='tpu-'||c.identifier AND u.email<>''
AND u.attributes->>'tpu_issuer'='https://oauth.tpu.ru'
AND u.attributes->>'tpu_subject'=c.identifier
AND u.attributes->>'email_verified_address'=u.email AND length(u.attributes->>'tpu_oidc_sub')>0
AND (SELECT count(*) FROM authentik_core_usersourceconnection
     WHERE source_id=c.source_id AND user_id=u.id)=1
AND (SELECT count(*) FROM authentik_core_user WHERE attributes->>'tpu_issuer'='https://oauth.tpu.ru'
     AND attributes->>'tpu_oidc_sub'=u.attributes->>'tpu_oidc_sub')=1
AND EXISTS (SELECT FROM authentik_stages_authenticator_totp_totpdevice t
            WHERE t.user_id=u.id AND t.confirmed AND t.last_t>=0)
ORDER BY c.identifier;
COMMIT;
""").splitlines()
    c.require(rows and rows.pop(0) == "policy-ok", "Review TPU gateway MFA policy")
    admins, developers = set(), set()
    groups = {"tpu-dev-admins": admins, "tpu-dev-developers": developers}
    for row in rows:
        group, _, uid = row.partition(":")
        c.require(group in groups and valid(uid) and uid not in groups[group], "Invalid verified panel member")
        groups[group].add(uid)
    c.require(len(admins) <= 100, "Invalid verified administrator set")
    return admins, developers


def file(path):
    return json.loads(c.secure(path, os.geteuid(), True).read_text())


def ids(core):
    users = core.call("read/ListUsers", service_users="Include")
    admins = [v for v in users if v["admin"]]
    c.require(len(admins) == 1 and admins[0]["username"] == "admin" and admins[0]["enabled"],
              "Check the emergency Core administrator")
    actions = {v["name"]: komodo.key(v) for v in core.call("read/ListActions", limit=0)}
    c.require(set(actions) == komodo.OPERATIONS and len(set(actions.values())) == 4, "Unexpected Actions")
    return dict(admin=komodo.key(admins[0]), actions=actions,
                host=komodo.key(core.call("read/GetServer", server=komodo.SERVER)))


def account_map(core):
    users = core.call("read/ListUsers", service_users="Include")
    names = {u["username"]: u for u in users}
    c.require(len(names) == len(users), "Ambiguous Core username")
    return names


def check(core, state):
    c.require(all(state[k] == v for k, v in ids(core).items()), "Controller resource identity changed")
    accounts = state["operators"]
    names = account_map(core)
    for uid, a in accounts.items():
        c.require(valid(uid) and a["username"] == "tpu-web-" + uid
                  and komodo.key(names[a["username"]]) == a["id"] and len(a["password"]) >= 32
                  and re.fullmatch(r"[a-f0-9]{48}", a["lease"]),
                  "Unexpected Core mapping")
    c.require({v for v in names if v.startswith("tpu-web-")} == {a["username"] for a in accounts.values()},
              "Unmanaged web operator")
    operators = {a["id"] for a in accounts.values()}
    terminal = state.get("terminal")
    allowed = set(state.get("terminal_users", []))
    c.require(len(operators) == len(accounts) and allowed <= accounts.keys() and (not allowed or terminal),
              "Invalid terminal assignment")
    if terminal:
        from terminal import controller
        controller.matches(core.call("read/GetServer", server=terminal), state["terminal_public"])
        c.require(controller.core_key(core) == state["core_public"] and allowed, "Unexpected terminal keys")
        policy.check_servers(core, komodo.key, terminal)
    else:
        c.require([s["name"] for s in core.call("read/ListServers", limit=0)] == [komodo.SERVER]
                  and not core.call("read/ListOnboardingKeys"), "Unexpected server registration")
    policy.check_permissions(core, komodo.key, operators, {accounts[uid]["id"] for uid in allowed},
                             terminal, state["admin"])
    for kind, name in [("Server", komodo.SERVER), *(("Action", n) for n in sorted(komodo.OPERATIONS))]:
        item = core.call("read/Get" + kind, **{kind.lower(): name})
        c.require(item["base_permission"] in ("None", {"level": "None", "specific": []}),
                  "Unexpected Core base permission")
    return True


def settings(state, db, logs):
    return dict(operators=state["operators"], actions=state["actions"], host=state["host"],
                terminal=state.get("terminal", ""), terminal_users=state.get("terminal_users", []),
                database=dict(username="admin", password=db), logs=dict(username="admin", password=logs))


def leases(state, authorized):
    # Never place TPU IDs, credentials or emails in a public runtime file.
    return "".join(a["lease"] + "\n" for uid, a in sorted(state["operators"].items()) if uid in authorized)


def developer_leases(developers, password):
    # Pseudonymize IDs in /run using the existing high-entropy private SSO
    # credential. These labels never authenticate a request or enter Komodo.
    c.require(len(password) >= 32 and len(developers) <= 1000, "Review developer panel credentials or count")
    return "".join(hmac.digest(password.encode(), ("project-dev-panels/v1:" + uid).encode(), "sha256").hex() + "\n"
                   for uid in sorted(developers))


def refresh():
    c.require(os.geteuid() == 0 and c.SITE == "dev", "Wrong SSO refresh target")
    try:
        state = file(c.KOMODO / OPERATORS)
        current, developers = eligible()
        c.atomic(LIVE, leases(state, current), 0o644)
    except BaseException:
        c.atomic(LIVE, "", 0o644)
        c.atomic(DEVELOPERS_LIVE, "", 0o644)
        c.atomic(TERMINAL_LIVE, "", 0o644)
        raise
    try:
        password = file(ROOT / "panels.json")["logs"]["password"]
        c.atomic(DEVELOPERS_LIVE, developer_leases(developers, password), 0o644)
    except BaseException:
        c.atomic(DEVELOPERS_LIVE, "", 0o644)
        raise
    # Agent problems close the terminal only. The other panels must remain
    # usable in order to diagnose an outage.
    try:
        if state.get("terminal"):
            from terminal import lifecycle
            lifecycle.verify_agent(state, quick=True)
        c.atomic(TERMINAL_LIVE, leases(state, current.intersection(state.get("terminal_users", []))), 0o644)
    except BaseException:
        c.atomic(TERMINAL_LIVE, "", 0o644)
        raise


def ready(path=SOCKET):
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as conn:
        conn.settimeout(15)
        conn.connect(str(path))
        conn.sendall(b"GET /_ready HTTP/1.1\r\nHost: devproject.red.tpu.ru\r\nX-Panel-Check: local\r\nConnection: close\r\n\r\n")
        response = http.client.HTTPResponse(conn)
        response.begin()
        return response.status == 204 and not response.read(1)


def verify_units():
    for unit in UNITS:
        c.require(c.secure(c.UNITS / unit).read_bytes() == c.resource("sso/" + unit)
                  and c.unit("show", "-p", "FragmentPath", "--value", unit) == str(c.UNITS / unit)
                  and not c.unit("show", "-p", "DropInPaths", "--value", unit)
                  and c.unit("show", "-p", "NeedDaemonReload", "--value", unit) == "no",
                  "SSO service definition drift")


def verify():
    c.require(os.geteuid() == 0 and c.secure(BINARY).read_bytes() == c.resource("sso/broker"),
              "Unexpected SSO executable")
    verify_units()
    info = SOCKET.lstat()
    c.require(stat.S_ISSOCK(info.st_mode) and info.st_uid == 0 and info.st_gid == 33
              and stat.S_IMODE(info.st_mode) == 0o660 and c.ok("systemctl", "is-enabled", LISTENER)
              and c.ok("systemctl", "is-active", LISTENER) and c.ok("systemctl", "is-enabled", REFRESH_TIMER)
              and c.ok("systemctl", "is-active", REFRESH_TIMER), "Check private SSO listener")
    c.secure(ROOT, private=True)
    state = file(c.KOMODO / OPERATORS)
    env = c.read_env(c.DEV_DIR / ".env")
    logs = file(ROOT / PASSWORD)
    current, developers = eligible()
    for path, wanted in ((LIVE, leases(state, current)),
                         (DEVELOPERS_LIVE, developer_leases(developers, logs["password"])),
                         (TERMINAL_LIVE, leases(state, current.intersection(state.get("terminal_users", []))))):
        c.require(c.secure(path).read_text() == wanted and 0 <= time.time() - path.stat().st_mtime < 80,
                  "Stale SSO panel list")
    if state.get("terminal"):
        from terminal import lifecycle
        lifecycle.verify_agent(state)
    c.require(env["DOZZLE_PASSWORD_HASH"] == logs["active"] and env["DBGATE_LOGIN"] == "admin"
              and file(ROOT / "panels.json") == settings(state, env["DBGATE_PASSWORD"], logs["password"]),
              "Check upstream credentials")
    c.require(ready(), "Panel authentication failed")
    c.require(c.ok("systemctl", "is-active", SERVICE) and c.unit("show", "-p", "User", "--value", SERVICE)
              == "project-dev-sso", "Review panel service")
    return True
