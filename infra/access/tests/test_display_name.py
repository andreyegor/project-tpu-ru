"""Check Authentik display names and identity attributes with synthetic TPU profiles."""
import ast
from pathlib import Path
import re
import time
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "authentik/tpu_source.py"


def functions():
    # Exercise actual adapter bodies without importing Django or contacting TPU.
    tree = ast.parse(SOURCE.read_bytes(), filename=str(SOURCE))
    nodes = []
    for node in tree.body:
        if isinstance(node, ast.ClassDef) and node.name == "TPUSource":
            nodes.extend(n for n in node.body if getattr(n, "name", "") == "get_base_user_properties")
        elif getattr(node, "name", "") in {
            "Refused", "check", "canonical_id", "directory_address", "directory_name", "verify"
        } or isinstance(node, ast.Import) and node.names[0].name == "unicodedata":
            nodes.append(node)
    env = dict(ISSUER="https://issuer.invalid", validate_email=lambda _: None, re=re, time=time)
    exec(compile(ast.Module(body=nodes, type_ignores=[]), "synthetic", "exec"), env)
    return env


class Tests(unittest.TestCase):
    person = {"familiya": "  Тестовая-Вторая ", "imya": "Проба", "otchestvo": "Тестовая"}

    @classmethod
    def setUpClass(cls):
        cls.adapter = functions()

    def properties(self, person, signed=False, owner="123", set_display=None):
        email = "trial@tpu.ru"
        identity = dict(email=email, message="OK", login="trial", user_id=123, name="Ignored")
        claims = {}
        if signed:
            identity.update(sub="opaque", email_verified=True)
            claims = dict(sub="opaque", name="Ignored")
        data = dict(user_id=123, email=email, lichnost=person, name="Ignored", login="Ignored")
        info = self.adapter["verify"](identity, {"data": data}, owner, {"username": "trial"}, claims)
        self.assertEqual(info["data"], {"user_id": "123"})
        if set_display is not None:
            info["set_display"] = set_display
        mapped = self.adapter["get_base_user_properties"](None, info)
        self.assertEqual(mapped["username"], "tpu-123")
        self.assertEqual(mapped["email"], email)
        self.assertEqual(mapped["attributes"], {
            "tpu_subject": "123",
            "tpu_issuer": "https://issuer.invalid",
            "tpu_method": "oidc" if signed else "personal",
            "tpu_email_proof": "oidc" if signed else "tpu-directory",
            "tpu_oidc_sub": "opaque" if signed else "oauth:user:123",
            "email_verified_address": email,
        })
        return mapped

    def test_mapping(self):
        for signed in (False, True):
            for person, expected in (
                (self.person, "Тестовая-Вторая Проба Тестовая"),
                (dict(familiya="Тест", imya="Е\u0308ж"), "Тест Ёж"),
                (dict(familiya="D’Test", imya="Test  Two", otchestvo=None), "D’Test Test Two"),
                (dict(familiya="A"*128, imya="B"*21), "A"*128 + " " + "B"*21),
            ):
                mapped = self.properties(person, signed)
                self.assertEqual(mapped["name"], expected)
                self.assertEqual(mapped["attributes.settings.navbar.userDisplay"], "name")

    def test_existing_ui_choice(self):
        mapped = self.properties(self.person, set_display=False)
        self.assertEqual(mapped["name"], "Тестовая-Вторая Проба Тестовая")
        self.assertNotIn("attributes.settings.navbar.userDisplay", mapped)
        self.assertNotIn("settings", mapped["attributes"])

    def test_fallback(self):
        invalid = [None, [], "test", {}, {"imya": "Test"}, dict(familiya="A"*128, imya="B"*22)]
        for key in self.person:
            for bad in (True, {}, [], 1, "A"*129, "A\nB", "A\u202eB", "A\x00B",
                        "A<script>B", "A1", "A@B", "-"):
                invalid.append(dict(self.person, **{key: bad}))
        for signed in (False, True):
            for person in invalid:
                with self.subTest(signed=signed, person=person):
                    mapped = self.properties(person, signed)
                    self.assertEqual(mapped["name"], "TPU 123")
                    self.assertNotIn("attributes.settings.navbar.userDisplay", mapped)

    def test_same_name_does_not_link_accounts(self):
        for signed in (False, True):
            with self.assertRaises(self.adapter["Refused"]):
                self.properties(self.person, signed, owner="321")


if __name__ == "__main__":
    unittest.main()
