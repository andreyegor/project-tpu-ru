"""Dev only. A private, unprivileged PTY relay. Host authentication is entirely su/PAM."""
import os
import pwd
import select
import signal
import socket
import struct
import sys
import termios
import tty

SOCKET = "/run/tpu-terminal-login.sock"
HEADER = struct.Struct("!HH")
CHUNK = 16384


def write(fd, data):
    while data:
        data = data[os.write(fd, data):]


def account(name):
    entry = pwd.getpwnam(name)
    uid = entry.pw_uid
    if not 0 < uid < 1000 or entry.pw_shell != "/usr/sbin/nologin":
        raise RuntimeError("Unexpected system account")
    return uid


def connect():
    # A fresh Komodo PTY always starts here. There is no command interpreter,
    # account selector, shell history or credential fallback on the agent.
    if os.getuid() != account("tpu-terminal") or not os.isatty(0) or not os.isatty(1):
        raise RuntimeError("Expected the native agent PTY")
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as peer:
        tty.setraw(0)
        peer.connect(SOCKET)
        # An activation socket is bound and listens in PID 1, as root.
        _, owner, _ = struct.unpack("3i", peer.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))
        if owner != 0:
            raise RuntimeError("Unexpected login listener")
        write(1, b"project-dev-vm / ops-user  -  Linux login\r\n")
        changed = True

        def resize(*_):
            nonlocal changed
            changed = True

        signal.signal(signal.SIGWINCH, resize)
        while True:
            if changed:
                changed = False
                rows, cols = termios.tcgetwinsize(0)
                peer.sendall(HEADER.pack(rows or 24, cols or 80))
            ready = select.select([peer, 0], [], [], 0.25)[0]
            if peer in ready:
                data = peer.recv(CHUNK)
                if not data:
                    return
                write(1, data)
            if 0 in ready:
                data = os.read(0, CHUNK)
                if not data:
                    return
                peer.sendall(HEADER.pack(0, len(data)) + data)


def read(peer, size):
    data = b""
    while len(data) < size:
        chunk = peer.recv(size - len(data))
        if not chunk:
            raise EOFError
        data += chunk
    return data


def resize_pty(fd, rows, cols):
    if not (1 <= rows <= 1000 and 1 <= cols <= 1000):
        raise ValueError("Invalid size")
    termios.tcsetwinsize(fd, (rows, cols))


def login():
    # systemd passes one connected local socket. Both callers must be distinct
    # locked users. Running su as root would silently skip authentication.
    if os.getuid() != account("tpu-console") or os.getuid() == account("tpu-terminal"):
        raise RuntimeError("Refusing privileged or shared PAM caller")
    with socket.socket(fileno=0) as peer:
        _, uid, _ = struct.unpack("3i", peer.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))
        if peer.family != socket.AF_UNIX or peer.getsockname() != SOCKET or uid != account("tpu-terminal"):
            raise RuntimeError("Unexpected console peer")
        peer.settimeout(5)
        rows, cols = HEADER.unpack(read(peer, HEADER.size))
        peer.settimeout(None)
        pid, fd = os.forkpty()
        if pid == 0:
            try:
                resize_pty(0, rows, cols)
                os.closerange(3, 65536)
                os.execve("/usr/bin/su", ["su", "--login", "ops-user"],
                          {"TERM": "xterm-256color", "LANG": "C.UTF-8", "PATH": "/usr/bin:/bin"})
            finally:
                os._exit(126)
        try:
            while True:
                ready = select.select([peer, fd], [], [])[0]
                if fd in ready:
                    data = os.read(fd, CHUNK)
                    if not data:
                        return
                    peer.sendall(data)
                if peer in ready:
                    rows, value = HEADER.unpack(read(peer, HEADER.size))
                    if rows:
                        resize_pty(fd, rows, value)
                    elif 0 < value <= CHUNK:
                        write(fd, read(peer, value))
                    else:
                        raise ValueError("Invalid input")
        finally:
            # Losing the browser destroys the PTY. systemd also terminates
            # the instance's cgroup on disconnect, revocation or agent stop.
            os.close(fd)


if __name__ == "__main__":
    if not sys.flags.isolated or os.geteuid() == 0 or os.geteuid() != os.getuid():
        sys.exit(1)
    try:
        if sys.argv[1:] == ["connect"]:
            connect()
        elif sys.argv[1:] == ["login"]:
            login()
        else:
            sys.exit(1)
    except (EOFError, BrokenPipeError, ConnectionResetError):
        pass
    except OSError as exc:
        if exc.errno != 5:  # EIO on a closed Linux PTY
            sys.exit(1)
