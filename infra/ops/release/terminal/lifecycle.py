"""Native, unprivileged dev-terminal. Verify the existing agent before granting access."""
import grp
import os
import pwd
import stat
from pathlib import Path

import common as c
import panel_sso as sso

from . import artifact, controller

USER = "tpu-terminal"
AGENT = "tpu-terminal-agent.service"
BIN = Path("/usr/local/libexec/tpu-terminal/periphery")
CONFIG = Path("/etc/tpu-terminal")
STATE = Path("/var/lib/tpu-terminal")
PROFILE = Path("/etc/apparmor.d/tpu-terminal-agent")
PROFILES = Path("/sys/kernel/security/apparmor/profiles")
KEYS = CONFIG / "identity.json"
UNIT = c.UNITS / AGENT
LOGIN_SOCKET = c.UNITS / "tpu-terminal-login.socket"
LOGIN_TEMPLATE = c.UNITS / "tpu-terminal-login@.service"
SOCKET = Path("/run/tpu-terminal-login.sock")
CONSOLE = BIN.parent / "console.py"
LOGIN_USER = "tpu-console"
LABELS = {"tpu-terminal-agent (enforce)", "tpu-terminal-diagnostics (enforce)"}


def account():
    user = pwd.getpwnam(USER)
    group = grp.getgrnam(USER)
    c.require(0 < user.pw_uid < 1000 and user.pw_gid == group.gr_gid and 0 < group.gr_gid < 1000
              and user.pw_dir == "/nonexistent" and user.pw_shell == "/usr/sbin/nologin" and not group.gr_mem
              and user.pw_gecos == "TPU dev diagnostic terminal"
              and os.getgrouplist(USER, group.gr_gid) == [group.gr_gid]
              and c.run("passwd", "-S", USER).split()[1] == "L", "Review diagnostic user or group")
    return user.pw_uid, user.pw_gid


def root():
    c.require(os.geteuid() == 0 and c.SITE == "dev", "Wrong diagnostic target")


def labels():
    return {line for line in PROFILES.read_text().splitlines() if line.startswith("tpu-terminal-")}


def login_account():
    user = pwd.getpwnam(LOGIN_USER)
    group = grp.getgrnam(LOGIN_USER)
    c.require(0 < user.pw_uid < 1000 and 0 < user.pw_gid == group.gr_gid < 1000
              and user.pw_shell == "/usr/sbin/nologin" and user.pw_dir == "/nonexistent"
              and user.pw_gecos == "TPU dev PAM login" and not group.gr_mem
              and os.getgrouplist(LOGIN_USER, group.gr_gid) == [group.gr_gid]
              and c.run("passwd", "-S", LOGIN_USER).split()[1] == "L",
              "Review locked local PAM caller")
    return user.pw_uid


def manifest():
    return {PROFILE: c.resource("terminal/apparmor"), CONSOLE: c.resource("terminal/console.py"),
            LOGIN_TEMPLATE: c.resource("terminal/login@.service"), LOGIN_SOCKET: c.resource("terminal/login.socket"),
            UNIT: c.resource("terminal/agent.service")}


def verify_files():
    for path, content in manifest().items():
        c.require(c.secure(path).read_bytes() == content and stat.S_IMODE(path.stat().st_mode) == 0o644,
                  "Diagnostic unit or policy changed")
    c.require(c.secure(BIN.parent).is_dir() and stat.S_IMODE(c.secure(BIN).stat().st_mode) == 0o755,
              "Diagnostic executable mode changed")
    artifact.verify(BIN.read_bytes())
    for path in (UNIT, LOGIN_TEMPLATE, LOGIN_SOCKET):
        name = path.name.replace("@.", "@check.")
        c.require(c.unit("show", "-p", "FragmentPath", "--value", name) == str(path)
                  and not c.unit("show", "-p", "DropInPaths", "--value", name)
                  and c.unit("show", "-p", "NeedDaemonReload", "--value", name) == "no",
                  "Terminal systemd settings changed")
    c.require(login_account() != account()[0], "Login caller must be separate from Periphery")


def process(pid, uid, gid):
    c.require(type(pid) is int and pid > 1, "Missing diagnostic process")
    proc = Path("/proc") / str(pid)
    status = dict(s.split(":", 1) for s in (proc / "status").read_text().splitlines() if ":" in s)
    c.require(status["NoNewPrivs"].strip() == "1" and all(int(status[k], 16) == 0 for k in
              ("CapEff", "CapBnd", "CapInh", "CapPrm", "CapAmb"))
              and {int(v) for v in status["Uid"].split()} == {uid}
              and {int(v) for v in status["Gid"].split()} == {gid}
              and {int(v) for v in status["Groups"].split()} <= {gid}
              and (proc / "cgroup").read_text().strip() == "0::/system.slice/" + AGENT,
              "Unexpected diagnostic credentials or cgroup")
    return proc


def service_pid():
    return int(c.unit("show", "-p", "MainPID", "--value", AGENT))


def verify_agent(state, quick=False):
    root()
    saved = sso.file(KEYS)
    c.require(saved["agent"] == controller.public(state["terminal_public"])
              and saved["core"] == controller.public(state["core_public"]) and saved["server"] == state["terminal"]
              and c.secure(CONFIG / "core.pub").read_text() == saved["core"]
              and c.digest(c.secure(CONFIG / "agent.key", private=True).read_bytes()) == saved["digest"],
              "Native keys or registration changed")
    c.require(c.ok("systemctl", "is-active", "--quiet", AGENT), "Native agent is not running")
    sock = SOCKET.lstat()
    c.require(stat.S_ISSOCK(sock.st_mode) and stat.S_IMODE(sock.st_mode) == 0o660
              and sock.st_uid == 0 and sock.st_gid == saved["account"][1]
              and c.ok("systemctl", "is-active", "--quiet", LOGIN_SOCKET.name),
              "Check private host login socket")
    proc = process(service_pid(), *saved["account"])
    c.require((proc / "attr/current").read_text().strip() == "tpu-terminal-agent (enforce)",
              "Agent AppArmor profile inactive")
    if not quick:
        verify_files()
        c.require(list(account()) == saved["account"] and labels() == LABELS
                  and (proc / "exe").resolve(strict=True) == BIN and os.path.samefile(proc / "exe", BIN)
                  and c.secure(STATE / "connected", saved["account"][0], True).stat().st_size > 0,
                  "Review enforced profiles, native connection and unit")
    return True
