"""Offline policy checks. No credentials, access to a controller or Linux host required."""
import sys
from pathlib import Path
from runpy import run_path

ROOT = Path(__file__).resolve().parent
POLICY = run_path(str(ROOT / "policy.py"))
HOST, SERVER, ADMIN, OPERATOR = (c * 24 for c in "abcd")
NAMES = ("dev-deploy", "dev-maintenance-on", "dev-maintenance-off", "dev-maintenance-status")
ACTIONS = {name: str(i) * 24 for i, name in enumerate(NAMES)}


def rejects(fn):
    try:
        fn()
    except RuntimeError:
        return
    raise AssertionError("Accepted an unauthorized diagnostic grant")


class Core:
    def __init__(self, terminal):
        self.user = dict(id=OPERATOR, enabled=True, admin=False, config={"type": "Local"}, all={"Server": "None"})
        self.rights = [self.grant("Server", HOST, "Read")]
        self.rights += [self.grant("Action", v, "Execute") for v in ACTIONS.values()]
        if terminal:
            self.rights.append(self.grant("Server", SERVER, "Read", "Terminal"))

    def grant(self, kind, ident, level, *specific):
        return dict(user_target={"type": "User", "id": OPERATOR}, resource_target={"type": kind, "id": ident},
                    level=level, specific=list(specific))

    def call(self, method, **_):
        return {"read/ListUsers": [self.user, dict(id=ADMIN, enabled=True, admin=True)],
                "read/GetServer": {"id": HOST}, "read/ListActions": [{"name": k, "id": v} for k, v in ACTIONS.items()],
                "read/ListUserGroups": [], "read/ListUserTargetPermissions": self.rights}[method]

    def check(self, terminal):
        POLICY["check_permissions"](self, lambda x: x["id"], [OPERATOR], [OPERATOR] if terminal else [],
                                    SERVER if terminal else None, ADMIN)


def test():
    assert sys.flags.isolated and __debug__
    for enabled in (False, True):
        core = Core(enabled)
        core.check(enabled)
        rejects(lambda: core.check(not enabled))
        for name, val in (("admin", True), ("super_admin", True), ("enabled", False), ("create_server_permissions", True),
                          ("all", {"Server": "Read"}), ("config", {"type": "Service"})):
            before = core.user.copy()
            core.user[name] = val
            rejects(lambda: core.check(enabled))
            core.user = before
        core.rights.append(core.grant("Server", HOST, "Read", "Terminal"))
        rejects(lambda: core.check(enabled))
        core.rights.pop()
        for i, grant in enumerate(core.rights):
            for invalid in (dict(level="Write"), dict(specific=["Terminal", "Inspect"]),
                            dict(user_target={"type": "User", "id": ADMIN}), dict(level="None", specific=[])):
                core.rights[i] = dict(grant, **invalid)
                rejects(lambda: core.check(enabled))
            core.rights[i] = grant
        core.check(enabled)
    rejects(lambda: POLICY["expected_grants"](HOST, ACTIONS, HOST))
    rejects(lambda: POLICY["expected_grants"](HOST, {**ACTIONS, "extra": "e" * 24}))
    print("Dev terminal: exact operator, host, Action and optional terminal permissions passed")


if __name__ == "__main__":
    test()
