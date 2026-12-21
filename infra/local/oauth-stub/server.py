import html
import json
import os
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlencode, urlsplit, urlunsplit


ACCOUNTS = (
    ("local-admin", "Администратор"),
    ("local-student", "Студент"),
    ("local-mentor", "Ментор"),
    ("local-moderator", "Модератор"),
    ("local-teacher", "Преподаватель"),
    ("local-curator", "Куратор"),
    ("local-user", "Пользователь"),
    ("local-roop", "РООП"),
)

LOOPBACK_HOSTS = frozenset(("localhost", "127.0.0.1", "::1"))
LOOPBACK_NETLOC_RE = re.compile(
    r"(?:localhost|127\.0\.0\.1|\[::1\])(:\d{1,5})?",
    re.IGNORECASE,
)
CLIENT_ID = "local-showcase"
RESPONSE_TYPE = "code"


class OAuthStubHandler(BaseHTTPRequestHandler):
    def log_request(self, code="-", size="-"):
        # The default request line includes OAuth state, challenge and code.
        self.log_message('"%s" %s %s', self.requestline.partition("?")[0], code, size)

    def do_GET(self):
        try:
            target = urlsplit(self.path)
        except ValueError:
            self._send_error(400, "invalid_request", "malformed request URL")
            return
        if target.path == "/healthz":
            self._send_json(200, {"status": "ok"})
            return
        if target.path == "/authorize":
            params = parse_qs(target.query, keep_blank_values=True)
            if any(len(values) != 1 for values in params.values()):
                self._send_error(400, "invalid_request", "duplicate OAuth parameter")
                return
            query = {key: values[0] for key, values in params.items()}
            for validator in (
                self._validate_client_id,
                self._validate_response_type,
                self._validate_state,
                self._validate_code_challenge,
                self._validate_redirect_uri,
            ):
                failure = validator(query)
                if failure:
                    self._send_error(400, *failure)
                    return
            if "code" in query:
                requested_code = query["code"]
                if requested_code not in {code for code, _ in ACCOUNTS}:
                    self._send_error(
                        400,
                        "unknown_code",
                        f"unknown account code {requested_code!r}")
                    return
                redirect_uri = urlsplit(query["redirect_uri"])
                callback_query = parse_qs(redirect_uri.query, keep_blank_values=True)
                callback_query["code"] = query["code"]
                callback_query["state"] = query["state"]
                location = urlunsplit(redirect_uri._replace(
                    query=urlencode(callback_query, doseq=True),
                ))
                self.send_response(302)
                self.send_header("Location", location)
                self.send_header("Cache-Control", "no-store")
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            links = "".join(
                f'<li><a class="account" data-code="{code}"'
                f' href="/authorize?{html.escape(urlencode({**query, "code": code}))}">'
                f'{html.escape(label)}</a></li>'
                for code, label in ACCOUNTS
            )
            self._send_html(200, (
                '<!doctype html><html lang="ru"><head>'
                '<meta name="viewport" content="width=device-width, initial-scale=1">'
                '<title>Локальный вход</title></head><body>'
                f'<h1>Выберите тестовый аккаунт</h1><ul>{links}</ul></body></html>'
            ))
            return
        self._send_json(404, {"error": "not_found"})

    def _validate_client_id(self, query):
        if query.get("client_id") != CLIENT_ID:
            return "invalid_client_id", f"client_id must be {CLIENT_ID!r}"
        return None

    def _validate_response_type(self, query):
        if query.get("response_type") != RESPONSE_TYPE:
            return "invalid_response_type", "response_type must be \"code\""
        return None

    def _validate_state(self, query):
        if not query.get("state", "").strip():
            return "missing_state", "state parameter is required"
        return None

    def _validate_code_challenge(self, query):
        if not query.get("code_challenge", "").strip():
            return "missing_code_challenge", (
                "PKCE code_challenge parameter is required")
        if query.get("code_challenge_method") != "S256":
            return "invalid_code_challenge_method", "code_challenge_method must be S256"
        return None

    def _validate_redirect_uri(self, query):
        raw = query.get("redirect_uri")
        if not raw:
            return "invalid_redirect_uri", (
                "redirect_uri must be an absolute http(s) URL")
        # Browsers and urlsplit can interpret these characters differently.
        if "\\" in raw or any(not (0x21 <= ord(char) <= 0x7E) for char in raw):
            return "invalid_redirect_uri", (
                "redirect_uri must not contain backslash, control"
                " or non-ASCII characters")
        try:
            parts = urlsplit(raw)
        except ValueError:
            return "invalid_redirect_uri", (
                "redirect_uri is a structurally malformed URL")
        if parts.scheme not in ("http", "https"):
            return "invalid_redirect_uri", (
                "redirect_uri must be an absolute http(s) URL")
        if "#" in raw:
            return "invalid_redirect_uri", "redirect_uri must not contain a fragment"
        netloc = LOOPBACK_NETLOC_RE.fullmatch(parts.netloc)
        if netloc is None:
            return "invalid_redirect_uri", (
                "redirect_uri host must be localhost, 127.0.0.1 or [::1]"
                " without userinfo and with a valid optional port")
        port = netloc.group(1)
        if port and not 1 <= int(port[1:]) <= 65535:
            return "invalid_redirect_uri", "redirect_uri port is out of range"
        hostname = parts.hostname
        if hostname is None or hostname.lower() not in LOOPBACK_HOSTS:
            return "invalid_redirect_uri", (
                "redirect_uri host must be localhost, 127.0.0.1 or [::1]")
        return None

    def _send_error(self, status, error, description):
        self._send_json(
            status, {"error": error, "error_description": description})

    def _send_json(self, status, payload):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _send_html(self, status, page):
        body = page.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def create_server(host, port):
    return ThreadingHTTPServer((host, port), OAuthStubHandler)


if __name__ == "__main__":
    port = int(os.environ.get("PORT", "8000"))
    create_server("0.0.0.0", port).serve_forever()
