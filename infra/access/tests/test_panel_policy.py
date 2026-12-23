"""Exercise the actual Authentik expressions and upgrade against synthetic records."""
import ast
import hashlib
import hmac
import os
from pathlib import Path
import runpy
import sys
from textwrap import dedent, indent
from types import SimpleNamespace as Record
import unittest
from unittest.mock import Mock, patch

SOURCE = Path(__file__).resolve().parents[1] / "authentik"


class Rows(list):
    """Only the Django query operations used by the policy."""

    def select_for_update(self):
        return self

    def filter(self, **fields):
        return Rows(row for row in self if all(getattr(row, k) == v for k, v in fields.items()))

    def get(self, **fields):
        row, = self.filter(**fields)
        return row

    def count(self):
        return len(self)


class PanelPolicy(unittest.TestCase):
    def setUp(self):
        app = Record(slug="tpu-dev-access", policy_engine_mode="all", provider=Record(name="TPU dev gateway"))
        stage = Record(name="tpu-verify-otp", device_classes=["totp"], last_auth_threshold="seconds=0",
                       not_configured_action="configure")
        blueprint = (SOURCE / "dev-access.yaml").read_text()
        admission = Record(pk=1, name="tpu-dev-admission",
                           expression=dedent(blueprint.split("expression: |\n", 1)[1].split("\n  #", 1)[0]).strip())
        self.extra = Record(pk=2, name="tpu-dev-admin-login-totp", save=Mock())
        self.bindings = Rows(Record(target=app, policy=p, policy_id=p.pk, order=i, enabled=True,
                                    negate=False, dry_run=False, failure_result=False, expires=None)
                             for i, p in ((0, admission), (10, self.extra)))
        self.devices = Mock()
        modules = {
            "django.db": Record(transaction=Record(atomic=lambda fn: fn)),
            "authentik.core.models": Record(Application=Record(objects=Rows([app]))),
            "authentik.policies.expression.models": Record(
                ExpressionPolicy=Record(objects=Rows([admission, self.extra]))),
            "authentik.policies.models": Record(PolicyBinding=Record(objects=self.bindings)),
            "authentik.stages.authenticator_validate.models": Record(
                AuthenticatorValidateStage=Record(objects=Rows([stage]))),
            "authentik.events.signals": Record(get_login_event=lambda request: request.event),
            "authentik.stages.authenticator_totp.models": Record(TOTPDevice=Record(objects=self.devices)),
            "authentik.flows.stage": Record(PLAN_CONTEXT_PENDING_USER_IDENTIFIER="label"),
        }
        self.enterContext(patch.dict(sys.modules, modules))
        self.enterContext(patch.dict(os.environ, INITIAL_ADMIN_TPU_USER_ID=""))
        policy = runpy.run_path(str(SOURCE / "panel_policy.py"))
        self.configure, self.rule = policy["configure"], policy["RULE"]
        self.extra.expression = self.rule.replace('name__in=("tpu-dev-admins", "tpu-dev-developers")',
                                                  'name="tpu-dev-admins"')
        source = ast.parse((SOURCE / "tpu_source.py").read_text())
        otp = next(n for n in source.body if isinstance(n, ast.FunctionDef) and n.name == "needs_otp")
        scope = {"os": os}
        exec(compile(ast.Module(body=[otp], type_ignores=[]), "needs_otp", "exec"), scope)
        exec("def evaluate(request):\n" + indent(self.rule, "    "), scope)
        self.needs_otp, self.evaluate = scope["needs_otp"], scope["evaluate"]

    def test_setup_and_session(self):
        for role in ("developers", "admins", "testers", "analysts"):
            with self.subTest(role=role):
                privileged = role in ("developers", "admins")
                groups = Record(filter=lambda name__in: Record(exists=lambda: "tpu-dev-" + role in name__in))
                user = Record(groups=groups, pk=1, is_superuser=False)
                self.devices.filter.return_value.exists.return_value = False
                self.assertEqual(self.needs_otp({"pending_user": user}), privileged)
                http = Record(event=None)
                request = Record(user=user, http_request=http)
                self.assertEqual(self.evaluate(request), not privileged)
                if not privileged:
                    continue
                device = dict(app="authentik_stages_authenticator_totp", model_name="totpdevice", pk=2)
                event = Record(action="login", user={"pk": 1}, context={"auth_method": "auth_mfa",
                               "auth_method_args": {"mfa_devices": [device]}})
                http.event = event
                self.assertFalse(self.evaluate(request))
                self.devices.filter.assert_called_with(pk=2, user=user, confirmed=True, last_t__gte=0)
                self.devices.filter.return_value.exists.return_value = True
                self.assertTrue(self.evaluate(request))
                with patch.dict(event.user, pk=3):
                    self.assertFalse(self.evaluate(request))
                with patch.dict(event.context, auth_method="password"):
                    self.assertFalse(self.evaluate(request))
                with patch.dict(device, model_name="other"):
                    self.assertFalse(self.evaluate(request))

    def test_upgrade_explicit_and_idempotent(self):
        with self.assertRaises(ValueError):
            self.configure("check")
        self.extra.save.assert_not_called()
        self.configure("upgrade-panel-mfa")
        self.assertEqual(self.extra.expression, self.rule)
        # A stale digest would close every panel on the next grant refresh.
        refresh = (SOURCE.parents[1] / "ops/release/panel_sso.py").read_text()
        self.assertIn(f"(10,'{self.extra.name}','{hashlib.sha256(self.rule.encode()).hexdigest()}')", refresh)
        self.configure("upgrade-panel-mfa")
        self.configure("check")
        self.extra.save.assert_called_once_with(update_fields=["expression"])

    def test_upgrade_rejects_drift(self):
        self.bindings[1].enabled = False
        with self.assertRaises(ValueError):
            self.configure("upgrade-panel-mfa")
        self.bindings[1].enabled = True
        self.extra.expression += "\n"
        with self.assertRaises(ValueError):
            self.configure("upgrade-panel-mfa")
        self.extra.save.assert_not_called()

    def test_developer_lease_matches_broker(self):
        source = ast.parse((SOURCE.parents[1] / "ops/release/panel_sso.py").read_text())
        lease = next(n for n in source.body if isinstance(n, ast.FunctionDef) and n.name == "developer_leases")
        scope = {"hmac": hmac, "c": Record(require=self.assertTrue)}
        exec(compile(ast.Module(body=[lease], type_ignores=[]), "developer_leases", "exec"), scope)
        password = "synthetic-only-generated-upstream-credential-log"
        self.assertEqual(scope["developer_leases"]({"2147001798"}, password),
                         "1a826852c683d9aa8f5ef3320e15a537cf48579ed46da34a9817f24679a55bd4\n")
        self.assertEqual(scope["developer_leases"](set(), password), "")


if __name__ == "__main__":
    unittest.main()
