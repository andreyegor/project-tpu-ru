import io
import json
import sys
import unittest
from contextlib import redirect_stderr, redirect_stdout
from unittest.mock import call, patch
from urllib.error import HTTPError

from local_modules import smoke


def recruiting_projects():
    return [{"id": pid, "status": "Recruiting"} for pid in ("AtR2Wn3l", "XnOVKCvP", "aVJb9TQK")]


class SmokeTests(unittest.TestCase):
    def run_checks(self, replies, *options):
        args = [
            "smoke.py",
            "--frontend-url",
            "http://main/",
            "--admin-url",
            "http://admin",
            "--backend-url",
            "http://backend/",
            "--timeout",
            "3",
            *options,
        ]
        output = io.StringIO()
        with (
            patch.object(sys, "argv", args),
            redirect_stdout(output),
            patch.object(smoke, "http_get", side_effect=replies) as get,
            patch.object(smoke.time, "sleep") as sleep,
        ):
            status = smoke.main()
        return status, output.getvalue(), get, sleep

    def test_six_probes_retry_only_unready_services_and_use_the_correct_proxies(self):
        projects = json.dumps({"hits": recruiting_projects(), "total": 3})
        status, output, get, sleep = self.run_checks(
            [
                TimeoutError(),
                (200, "[]"),
                (200, 'ТПУ | Витрина проектов <div id="root">'),
                (200, "[]"),
                (200, 'Витрина проектов ТПУ — Панель управления <div id="root">'),
                (200, "[]"),
                (200, '{"total":0,"hits":[]}'),
                (200, projects),
            ],
            "--retries",
            "2",
            "--retry-delay",
            "0.5",
        )
        self.assertEqual(status, 0)
        self.assertEqual(output.count("[PASS]"), 6)
        self.assertEqual(sleep.call_args_list, [call(0.5), call(0.5)])
        self.assertEqual(
            get.call_args_list,
            [
                call("http://backend/api/tags", 3),
                call("http://backend/api/tags", 3),
                call("http://main/", 3),
                call("http://main/api/tags", 3),
                call("http://admin/", 3),
                call("http://admin/api/tags", 3),
                call("http://main/api/projects?status=Recruiting&limit=100", 3),
                call("http://main/api/projects?status=Recruiting&limit=100", 3),
            ],
        )

    def test_reports_all_failed_probes_and_limits_output(self):
        status, output, get, sleep = self.run_checks(
            [
                (500, "error\n" + "x" * 1000),
                (503, "not ready"),
                (200, "{}"),
                (200, 'ТПУ | Витрина проектов <div id="root">'),
                (200, "not JSON"),
                (404, ""),
            ],
            "--retries",
            "1",
        )
        self.assertEqual(status, 1)
        self.assertEqual(get.call_count, 6)
        sleep.assert_not_called()
        self.assertEqual(output.count("[FAIL]"), 6)
        self.assertIn("error xxx", output)
        self.assertIn("…", output)
        self.assertNotIn("x" * 300, output)
        self.assertIn("smoke: FAILED", output)

    def test_rejects_malformed_results_and_missing_or_wrong_status(self):
        hits = recruiting_projects()
        for body in (
            "invalid",
            "[]",
            '{"total":1,"hits":{}}',
            json.dumps({"total": True, "hits": hits}),
            json.dumps({"total": 3, "hits": [None, *hits[1:]]}),
            json.dumps({"total": 3, "hits": [dict(hits[0], status="Completed"), *hits[1:]]}),
        ):
            with self.subTest(body=body), patch.object(smoke, "http_get", return_value=(200, body)):
                ok, description = smoke.fetch_projects("http://main/api/projects", 2)
                self.assertFalse(ok)
                self.assertTrue(description)

    def test_search_gets_extra_time_by_default_and_delays_must_be_finite(self):
        with patch.object(sys, "argv", ["smoke.py"]):
            args = smoke.parse_args()
            self.assertGreater(args.project_retries, args.retries)
        for option, value in (
            ("--retries", "0"),
            ("--timeout", "0"),
            ("--timeout", "nan"),
            ("--retry-delay", "-1"),
            ("--retry-delay", "inf"),
        ):
            with (
                self.subTest(option=option, value=value),
                patch.object(sys, "argv", ["smoke.py", option, value]),
                redirect_stderr(io.StringIO()),
                self.assertRaises(SystemExit) as exc,
            ):
                smoke.parse_args()
            self.assertEqual(exc.exception.code, 2)

    @unittest.expectedFailure
    def test_http_error_is_closed_after_reading_the_body(self):
        url = "http://backend/api/tags"
        error = HTTPError(url, 503, "Unavailable", {}, io.BytesIO(b"temporarily unavailable"))
        self.addCleanup(error.close)
        with patch.object(smoke.urllib.request, "urlopen", side_effect=error):
            self.assertEqual(smoke.http_get(url, 1), (503, "temporarily unavailable"))
        self.assertTrue(error.closed)
