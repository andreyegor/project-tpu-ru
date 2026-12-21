import io
import os
import subprocess
import tempfile
import unittest
from contextlib import ExitStack, redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import patch

from local_modules import stand


class StandTests(unittest.TestCase):
    def setUp(self):
        contexts = ExitStack()
        self.addCleanup(contexts.close)
        contexts.enter_context(patch.dict(os.environ, {}, clear=True))
        contexts.enter_context(redirect_stdout(io.StringIO()))
        contexts.enter_context(redirect_stderr(io.StringIO()))
        self.run_command = contexts.enter_context(patch.object(stand.subprocess, "run"))
        self.run_command.return_value = subprocess.CompletedProcess([], 0)

    def test_command_line_overrides_environment_and_passes_all_ports_to_compose(self):
        os.environ.update(COMPOSE_PROJECT_NAME="old", FRONTEND_PORT="1111", ADMIN_PORT="2222")
        result = stand.main(["--project", "test-new", "--frontend-port", "65535", "config"])
        self.assertEqual(result, 0)
        args, kwargs = self.run_command.call_args
        self.assertEqual(
            args[0],
            [
                "docker",
                "compose",
                "--project-name",
                "test-new",
                "-f",
                stand.COMPOSE_FILE,
                "config",
                "--quiet",
            ],
        )
        self.assertEqual(kwargs["cwd"], stand.REPO_ROOT)
        self.assertEqual(
            kwargs["env"],
            {
                "COMPOSE_PROJECT_NAME": "test-new",
                "FRONTEND_PORT": "65535",
                "ADMIN_PORT": "2222",
                "BACKEND_PORT": "8080",
                "SCALAR_PORT": "8082",
                "DBGATE_PORT": "8081",
                "OAUTH_STUB_PORT": "8083",
            },
        )
        self.assertEqual(os.environ["FRONTEND_PORT"], "1111")

    def test_help_can_be_printed_without_contacting_docker(self):
        with patch.object(stand.sys, "argv", ["local-stand.py", "--help"]):
            self.assertEqual(stand.main(), 0)
        self.run_command.assert_not_called()

    def test_invalid_names_ports_and_conflicts_are_rejected_before_start(self):
        for args in (
            ["--project", "Wrong.Name"],
            ["--project", "-"],
            ["--backend-port", "0"],
            ["--admin-port", "65536"],
            ["--dbgate-port", "abc"],
            ["--scalar-port", "5173"],
        ):
            with self.subTest(args=args):
                self.assertEqual(stand.main([*args, "start"]), 2)
        for port in ("abc", "-1", "65536"):
            with patch.dict(os.environ, OAUTH_STUB_PORT=port):
                self.assertEqual(stand.main(["smoke"]), 2)
        self.assertEqual(stand.main(["logs", "--", "-d"]), 2)
        with tempfile.TemporaryDirectory() as directory, patch.object(stand, "REPO_ROOT", Path(directory)):
            self.assertEqual(stand.main(["restart"]), 2)
        self.run_command.assert_not_called()

    def test_restart_stops_without_removing_volumes_and_aborts_on_error(self):
        for status in (0, 17):
            with self.subTest(status=status):
                self.run_command.reset_mock()
                self.run_command.return_value = subprocess.CompletedProcess([], status)
                self.assertEqual(stand.main(["restart"]), status)
                commands = [c.args[0] for c in self.run_command.call_args_list]
                self.assertEqual(commands[0][2:4], ["--project-name", "tpu-local-dev"])
                expected = [["down"]] if status else [["down"], ["up", "-d", "--build", "--wait"]]
                self.assertEqual([cmd[6:] for cmd in commands], expected)

    def test_status_logs_and_seed_target_only_the_selected_project(self):
        os.environ["COMPOSE_PROJECT_NAME"] = "tests-52"
        self.assertEqual(stand.main(["status"]), 0)
        self.assertEqual(stand.main(["logs", "--follow", "backend", "admin"]), 0)
        self.assertEqual(stand.main(["seed"]), 0)
        status, logs, seed = [c.args[0] for c in self.run_command.call_args_list]
        self.assertEqual(status[3], "tests-52")
        self.assertEqual(status[6:], ["ps"])
        self.assertEqual(logs, [*status[:6], "logs", "-f", "backend", "admin"])
        self.assertEqual(seed[1:], [stand.SEED_SCRIPT, "--compose-project", "tests-52"])

    def test_smoke_checks_published_ports_before_delegating(self):
        def port(number):
            return subprocess.CompletedProcess([], 0, stdout=f"127.0.0.1:{number}\n")

        self.run_command.side_effect = [
            port(5101),
            port(5102),
            port(5103),
            subprocess.CompletedProcess([], 0),
        ]
        self.assertEqual(
            stand.main(
                ["--frontend-port", "5101", "--backend-port", "5102", "--admin-port", "5103", "smoke"]
            ),
            0,
        )
        commands = [c.args[0] for c in self.run_command.call_args_list]
        self.assertEqual(
            [cmd[6:] for cmd in commands[:3]],
            [["port", "frontend", "5173"], ["port", "backend", "8080"], ["port", "admin", "5174"]],
        )
        self.assertEqual(
            commands[3][1:],
            [
                stand.SMOKE_SCRIPT,
                "--frontend-url",
                "http://127.0.0.1:5101",
                "--backend-url",
                "http://127.0.0.1:5102",
                "--admin-url",
                "http://127.0.0.1:5103",
            ],
        )
        for response, code in ((port(5000), 2), (FileNotFoundError(), 127), (PermissionError(), 1)):
            self.run_command.reset_mock()
            self.run_command.side_effect = [response]
            self.assertEqual(stand.main(["smoke"]), code)
            self.run_command.assert_called_once()

    def test_init_creates_private_config_only_once(self):
        with (
            tempfile.TemporaryDirectory() as directory,
            patch.object(stand, "DEV_LOCAL_DIR", Path(directory)),
        ):
            root = Path(directory)
            self.assertEqual(stand.main(["init"]), 1)
            template = "TOKENS_SECRET_KEY=\nTOKENS_ENCRYPTION_KEY=\n"
            (root / ".env.example").write_text(template, encoding="utf-8")
            self.assertEqual(stand.main(["init"]), 0)
            config = root / ".env"
            self.assertEqual(config.stat().st_mode & 0o777, 0o600)
            self.assertTrue(all(line.split("=", 1)[1] for line in config.read_text().splitlines()))
            config.write_text("custom configuration\n", encoding="utf-8")
            self.assertEqual(stand.main(["init"]), 0)
            self.assertEqual(config.read_text(), "custom configuration\n")
