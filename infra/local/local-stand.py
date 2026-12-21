#!/usr/bin/env python3
import argparse
import base64
import os
import re
import secrets
import subprocess
import sys
from pathlib import Path

DEV_LOCAL_DIR = Path(__file__).resolve().parent
REPO_ROOT = DEV_LOCAL_DIR.parents[1]
COMPOSE_FILE = os.path.join(DEV_LOCAL_DIR, "compose.yml")
SEED_SCRIPT = os.path.join(DEV_LOCAL_DIR, "scripts", "seed.py")
SMOKE_SCRIPT = os.path.join(DEV_LOCAL_DIR, "scripts", "smoke.py")

DEFAULT_PROJECT = "tpu-local-dev"
PROJECT_ENV = "COMPOSE_PROJECT_NAME"
WORKSPACE_FILES = (
    "package.json",
    "pnpm-lock.yaml",
    "pnpm-workspace.yaml",
    "apps/frontend-main/package.json",
    "apps/frontend-admin/package.json",
    "packages/api-client/package.json",
    "packages/ui/package.json",
    "packages/eslint-config/package.json",
    "contracts/openapi.yaml",
)

# (dest, default, CLI-опция, env-переменная)
PORT_SPECS = (
    ("frontend_port", 5173, "--frontend-port", "FRONTEND_PORT"),
    ("admin_port", 5174, "--admin-port", "ADMIN_PORT"),
    ("backend_port", 8080, "--backend-port", "BACKEND_PORT"),
    ("dbgate_port", 8081, "--dbgate-port", "DBGATE_PORT"),
    ("scalar_port", 8082, "--scalar-port", "SCALAR_PORT"),
    ("oauth_stub_port", 8083, "--oauth-stub-port", "OAUTH_STUB_PORT"),
)

PORT_LABELS = (
    ("frontend-port", "frontend_port"),
    ("admin-port", "admin_port"),
    ("backend-port", "backend_port"),
    ("dbgate-port", "dbgate_port"),
    ("scalar-port", "scalar_port"),
    ("oauth-stub-port", "oauth_stub_port"),
)

RC_OS_ERROR = 1
RC_USAGE = 2
RC_DOCKER_MISSING = 127


def port_value(text):
    try:
        number = int(text)
    except ValueError:
        raise argparse.ArgumentTypeError(
            "порт должен быть целым числом, получено %r" % (text,)
        )
    if not 1 <= number <= 65535:
        raise argparse.ArgumentTypeError(
            "порт должен быть в диапазоне 1..65535, получено %r" % (text,)
        )
    return number


def build_parser():
    parser = argparse.ArgumentParser(
        prog="infra/local/local-stand.py",
        description=(
            "Настройки и lifecycle локального стека проекта ТПУ: "
            "docker compose + делегирование seed/smoke (только stdlib)."
        ),
        allow_abbrev=False,
    )
    parser.add_argument(
        "--project",
        dest="project",
        default=None,
        metavar="NAME",
        help="имя Compose-проекта (env %s, по умолчанию %s)"
        % (PROJECT_ENV, DEFAULT_PROJECT),
    )
    for dest, default, option, env_name in PORT_SPECS:
        parser.add_argument(
            option,
            dest=dest,
            type=port_value,
            default=None,
            metavar="N",
            help="порт %s (env %s, по умолчанию %d)"
            % (dest[:-5].replace("_", "-"), env_name, default),
        )

    sub = parser.add_subparsers(dest="command", metavar="COMMAND", required=True)
    sub.add_parser("init", help="создать .env с локальными ключами, сохранив существующий файл")
    sub.add_parser("start", help="docker compose up -d --build --wait")
    sub.add_parser("stop", help="docker compose down (никогда не с -v)")
    sub.add_parser(
        "restart",
        help="stop, затем start; при ошибке stop start не запускается",
    )
    sub.add_parser("status", help="docker compose ps")
    logs = sub.add_parser("logs", allow_abbrev=False, help="docker compose logs [--follow] [SERVICE ...]")
    logs.add_argument(
        "--follow", action="store_true", help="следить за выводом (передаёт -f)"
    )
    logs.add_argument(
        "services", nargs="*", metavar="SERVICE", help="имена сервисов compose"
    )
    sub.add_parser(
        "config",
        help="напечатать эффективные настройки и проверить compose config --quiet",
    )
    sub.add_parser("seed", help="делегировать infra/local/scripts/seed.py")
    sub.add_parser("smoke", help="сверить порты проекта и проверить HTTP через scripts/smoke.py")
    return parser


def resolve_project(args):
    if args.project is not None:
        return args.project
    from_env = os.environ.get(PROJECT_ENV)
    if from_env:
        return from_env
    return DEFAULT_PROJECT


def resolve_ports(args):
    ports = {}
    for dest, default, _option, env_name in PORT_SPECS:
        cli_value = getattr(args, dest, None)
        if cli_value is not None:
            ports[dest] = cli_value
            continue
        raw = os.environ.get(env_name)
        if raw is None or raw == "":
            ports[dest] = default
            continue
        try:
            number = int(raw)
        except ValueError:
            number = None
        if number is None or not 1 <= number <= 65535:
            print(
                "stack: невалидный порт %s=%r: ожидается целое число 1..65535"
                % (env_name, raw),
                file=sys.stderr,
            )
            return None
        ports[dest] = number
    return ports


def effective_env(project, ports):
    env = dict(os.environ)
    env[PROJECT_ENV] = project
    for _dest, _default, _option, env_name in PORT_SPECS:
        env[env_name] = str(ports[_dest])
    return env


def invoke(cmd, project, ports, *, stdout=None):
    try:
        return subprocess.run(
            cmd,
            cwd=REPO_ROOT,
            env=effective_env(project, ports),
            stdout=stdout,
            text=True,
            check=False,
        )
    except FileNotFoundError:
        print(
            "stack: не удалось запустить %r: исполняемый файл не найден. "
            "Убедитесь, что он установлен и доступен в PATH." % (cmd[0],),
            file=sys.stderr,
        )
        return subprocess.CompletedProcess(cmd, RC_DOCKER_MISSING)
    except OSError as exc:
        print("stack: ошибка запуска %r: %s" % (cmd[0], exc), file=sys.stderr)
        return subprocess.CompletedProcess(cmd, RC_OS_ERROR)


def run_subprocess(cmd, project, ports):
    return invoke(cmd, project, ports).returncode


def compose_cmd(verb, project, tail):
    return [
        "docker",
        "compose",
        "--project-name",
        project,
        "-f",
        COMPOSE_FILE,
        verb,
    ] + list(tail)


def print_settings_summary(project, ports):
    print("project: %s" % project)
    for label, dest in PORT_LABELS:
        print("%s: %d" % (label, ports[dest]))
    print("frontend-url: http://localhost:%d" % ports["frontend_port"])
    print("admin-url: http://localhost:%d" % ports["admin_port"])
    print("backend-url: http://localhost:%d" % ports["backend_port"])
    print("oauth-stub-url: http://localhost:%d" % ports["oauth_stub_port"])


def init_env():
    directory = Path(DEV_LOCAL_DIR)
    try:
        template = (directory / ".env.example").read_text(encoding="utf-8")
        for key in ("TOKENS_SECRET_KEY", "TOKENS_ENCRYPTION_KEY"):
            value = base64.b64encode(secrets.token_bytes(32)).decode("ascii")
            template = template.replace(f"{key}=\n", f"{key}={value}\n")
        fd = os.open(directory / ".env", os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        with os.fdopen(fd, "w", encoding="utf-8") as output:
            output.write(template)
    except FileExistsError:
        print("stack: infra/local/.env уже существует, оставлен без изменений")
        return 0
    except OSError as exc:
        print(f"stack: не удалось создать infra/local/.env: {exc}", file=sys.stderr)
        return RC_OS_ERROR
    print("stack: создан infra/local/.env с локальными ключами")
    return 0


def cmd_start(args, project, ports):
    return run_subprocess(compose_cmd("up", project, ("-d", "--build", "--wait")), project, ports)


def cmd_stop(args, project, ports):
    return run_subprocess(compose_cmd("down", project, ()), project, ports)


def cmd_restart(args, project, ports):
    rc = cmd_stop(args, project, ports)
    if rc != 0:
        return rc
    return cmd_start(args, project, ports)


def cmd_status(args, project, ports):
    return run_subprocess(compose_cmd("ps", project, ()), project, ports)


def cmd_logs(args, project, ports):
    tail = ["-f"] if args.follow else []
    tail.extend(args.services)
    return run_subprocess(compose_cmd("logs", project, tail), project, ports)


def cmd_config(args, project, ports):
    print_settings_summary(project, ports)
    return run_subprocess(compose_cmd("config", project, ("--quiet",)), project, ports)


def cmd_seed(args, project, ports):
    cmd = [sys.executable, SEED_SCRIPT, "--compose-project", project]
    return run_subprocess(cmd, project, ports)


def cmd_smoke(args, project, ports):
    # Порты из CLI могут принадлежать другому Compose-проекту.
    cmd = [sys.executable, SMOKE_SCRIPT]
    for service, internal in (("frontend", 5173), ("backend", 8080), ("admin", 5174)):
        lookup = compose_cmd("port", project, (service, str(internal)))
        result = invoke(lookup, project, ports, stdout=subprocess.PIPE)
        if result.returncode:
            print(f"stack: не удалось проверить порт {project}/{service}", file=sys.stderr)
            return result.returncode
        expected = f"127.0.0.1:{ports[service + '_port']}"
        if result.stdout.strip() != expected:
            print(
                f"stack: {project}/{service} не опубликован на {expected}. "
                "Укажите тот же проект и порты, что при запуске.",
                file=sys.stderr,
            )
            return RC_USAGE
        cmd.extend((f"--{service}-url", f"http://{expected}"))
    return run_subprocess(cmd, project, ports)


HANDLERS = {
    "start": cmd_start,
    "stop": cmd_stop,
    "restart": cmd_restart,
    "status": cmd_status,
    "logs": cmd_logs,
    "config": cmd_config,
    "seed": cmd_seed,
    "smoke": cmd_smoke,
}


def main(argv=None):
    if argv is None:
        argv = sys.argv[1:]
    parser = build_parser()
    try:
        args = parser.parse_args(list(argv))
    except SystemExit as exit_exc:
        code = exit_exc.code
        if code is None:
            return 0
        if isinstance(code, int):
            return code
        return RC_USAGE
    if args.command == "init":
        return init_env()
    project = resolve_project(args)
    if not re.fullmatch(r"[a-z0-9][a-z0-9_-]*", project):
        print("stack: некорректное имя Compose-проекта", file=sys.stderr)
        return RC_USAGE
    if args.command == "logs" and any(name.startswith("-") for name in args.services):
        print("stack: некорректное имя сервиса", file=sys.stderr)
        return RC_USAGE
    ports = resolve_ports(args)
    if ports is None:
        return RC_USAGE
    if args.command in ("config", "start", "restart", "smoke") and len(set(ports.values())) != len(ports):
        print("stack: порты сервисов должны различаться", file=sys.stderr)
        return RC_USAGE
    if args.command in ("start", "restart"):
        for filename in WORKSPACE_FILES:
            if not (REPO_ROOT / filename).is_file():
                print(
                    f"stack: не найден {filename}. Проверьте полноту рабочей копии.",
                    file=sys.stderr,
                )
                return RC_USAGE
    return HANDLERS[args.command](args, project, ports)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
