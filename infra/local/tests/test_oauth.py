import html
import json
import re
import threading
import unittest
from http.client import HTTPConnection
from unittest.mock import patch
from urllib.parse import parse_qs, urlencode, urlsplit
from urllib.request import ProxyHandler, build_opener

from local_modules import oauth, smoke


class OAuthStubTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = oauth.create_server("127.0.0.1", 0)
        cls.addClassCleanup(cls.server.server_close)
        worker = threading.Thread(target=cls.server.serve_forever, args=(0.01,), daemon=True)
        worker.start()
        cls.addClassCleanup(worker.join)
        cls.addClassCleanup(cls.server.shutdown)

    def setUp(self):
        log = patch.object(oauth.OAuthStubHandler, "log_message")
        self.log = log.start()
        self.addCleanup(log.stop)
        self.params = {
            "client_id": "local-showcase",
            "response_type": "code",
            "state": "test-flow / 1",
            "code_challenge": "test-challenge",
            "code_challenge_method": "S256",
            "redirect_uri": "http://localhost:5173/callback?tab=one&tab=two",
        }

    def get(self, path):
        conn = HTTPConnection(*self.server.server_address, timeout=3)
        try:
            conn.request("GET", path)
            response = conn.getresponse()
            body = response.read()
            self.assertEqual(int(response.headers["Content-Length"]), len(body))
            return response.status, response.headers, body.decode()
        finally:
            conn.close()

    def authorize(self, **params):
        return self.get("/authorize?" + urlencode({**self.params, **params}))

    def test_smoke_http_client_reads_success_and_error_bodies(self):
        host, port = self.server.server_address
        base = f"http://{host}:{port}"
        for path, code, payload in (
            ("/healthz", 200, {"status": "ok"}),
            ("/missing", 404, {"error": "not_found"}),
        ):
            with self.subTest(path=path):
                with patch.object(smoke.urllib.request, "urlopen", build_opener(ProxyHandler({})).open):
                    status, body = smoke.http_get(base + path, 3)
                self.assertEqual((status, json.loads(body)), (code, payload))

    def test_account_links_preserve_the_flow_and_redirect_back_to_the_requested_tab(self):
        status, headers, body = self.authorize()
        self.assertEqual(status, 200)
        self.assertEqual(headers["Cache-Control"], "no-store")
        self.assertEqual(headers["Referrer-Policy"], "no-referrer")
        links = re.findall(r'data-code="([^"]+)" href="([^"]+)">([^<]+)</a>', body)
        self.assertEqual([(code, label) for code, _, label in links], list(oauth.ACCOUNTS))
        for code, url, _ in links:
            with self.subTest(code=code):
                status, headers, body = self.get(html.unescape(url))
                self.assertEqual((status, body), (302, ""))
                self.assertEqual(headers["Cache-Control"], "no-store")
                target = urlsplit(headers["Location"])
                self.assertEqual(
                    (target.scheme, target.netloc, target.path), ("http", "localhost:5173", "/callback")
                )
                self.assertEqual(
                    parse_qs(target.query),
                    {"tab": ["one", "two"], "code": [code], "state": [self.params["state"]]},
                )
        self.assertEqual(self.log.call_count, len(links) + 1)
        for call in self.log.call_args_list:
            self.assertEqual(call.args[1], "GET /authorize")

    def test_ipv4_and_ipv6_loopback_callbacks_replace_old_parameters(self):
        for base in ("http://127.0.0.1", "https://[::1]:65535"):
            with self.subTest(base=base):
                status, headers, _ = self.authorize(
                    code="local-student", redirect_uri=base + "/?state=old&code=old"
                )
                self.assertEqual(status, 302)
                self.assertTrue(headers["Location"].startswith(base + "/?"))
                self.assertEqual(
                    parse_qs(urlsplit(headers["Location"]).query),
                    {"code": ["local-student"], "state": [self.params["state"]]},
                )

    def assert_rejected(self, response, error):
        status, headers, body = response
        self.assertEqual(status, 400)
        self.assertNotIn("Location", headers)
        self.assertEqual(json.loads(body)["error"], error)
        self.assertTrue(json.loads(body)["error_description"])

    def test_incomplete_or_duplicate_parameters_and_unknown_accounts(self):
        for param, value, error in (
            ("client_id", "other", "invalid_client_id"),
            ("response_type", "token", "invalid_response_type"),
            ("state", " ", "missing_state"),
            ("code_challenge", "", "missing_code_challenge"),
            ("code_challenge_method", "plain", "invalid_code_challenge_method"),
            ("code", "unknown", "unknown_code"),
        ):
            with self.subTest(param=param):
                self.assert_rejected(self.authorize(**{param: value}), error)
        self.assert_rejected(
            self.get("/authorize?" + urlencode(self.params) + "&state=two"), "invalid_request"
        )

    def test_invalid_callbacks_do_not_redirect(self):
        for target in (
            "",
            "/relative",
            "http://localhost:0",
            "http://127.0.0.1:65536",
            "https://example.test",
            "http://localhost/#fragment",
            "http://localhost/with space",
            "http://[::1",
            "http://user@localhost",
        ):
            with self.subTest(target=target):
                response = self.authorize(code="local-admin", redirect_uri=target)
                self.assert_rejected(response, "invalid_redirect_uri")
