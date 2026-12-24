"""Validate TPU admission and migrate MFA without modifying identities."""
import hashlib
from django.db import transaction
from authentik.core.models import Application
from authentik.policies.expression.models import ExpressionPolicy
from authentik.policies.models import PolicyBinding
from authentik.stages.authenticator_validate.models import AuthenticatorValidateStage

NAME = "tpu-dev-admin-login-totp"
PREVIOUS_RULE_SHA256 = "42aca10e1141b32b743ebe8472926bfefc15d58d90081129cb659853c26e1e50"
RULE = """
from authentik.events.signals import get_login_event
from authentik.stages.authenticator_totp.models import TOTPDevice

user = request.user
from data.entitlements import needs_panel_otp
if not needs_panel_otp(user):
    return True
event = get_login_event(request.http_request)
if not event or event.action != "login" or event.user.get("pk") != user.pk:
    return False
if event.context.get("auth_method") != "auth_mfa":
    return False
devices = (event.context.get("auth_method_args") or {}).get("mfa_devices") or []
for device in devices:
    if device.get("app") == "authentik_stages_authenticator_totp" and device.get("model_name") == "totpdevice":
        if TOTPDevice.objects.filter(pk=device.get("pk"), user=user, confirmed=True, last_t__gte=0).exists():
            return True
return False
""".strip()


@transaction.atomic
def configure(action):
    if not __debug__ or action not in ("install", "check", "upgrade-entitlements"):
        raise ValueError("Invalid policy operation or disabled checks")
    app = Application.objects.select_for_update().get(slug="tpu-dev-access")
    assert app.policy_engine_mode == "all" and app.provider.name == "TPU dev gateway"
    bindings = PolicyBinding.objects.select_for_update().filter(target=app)
    original = bindings.get(order=0, enabled=True, negate=False, dry_run=False, failure_result=False, expires=None)
    policies = ExpressionPolicy.objects.select_for_update()
    admission = policies.get(pk=original.policy_id, name="tpu-dev-admission")
    assert hashlib.sha256(admission.expression.encode()).hexdigest() == (
        "56acdc61b64e4df3dc26b5eec810d10ef0a4e351e5de0dc1ebfd1d6a34a3879b")
    stage = AuthenticatorValidateStage.objects.select_for_update().get(name="tpu-verify-otp")
    assert stage.device_classes == ["totp"] and stage.last_auth_threshold == "seconds=0"
    assert stage.not_configured_action == "configure"
    if action == "install":
        # An existing rule with different contents requires a separate review.
        extra, created = ExpressionPolicy.objects.get_or_create(name=NAME, defaults={"expression": RULE})
        if created:
            PolicyBinding.objects.create(target=app, policy=extra, order=10, enabled=True,
                                         negate=False, dry_run=False, failure_result=False)
    extra = policies.get(name=NAME)
    assert bindings.count() == 2
    bindings.get(order=10, policy=extra, enabled=True, negate=False, dry_run=False,
                 failure_result=False, expires=None)
    if extra.expression == RULE:
        return
    if action != "upgrade-entitlements" or hashlib.sha256(extra.expression.encode()).hexdigest() != PREVIOUS_RULE_SHA256:
        raise ValueError("Review the existing panel MFA policy")
    # Change only the three known clients, with all checks still mandatory.
    clients = list(Application.objects.filter(slug__in=("tpu-dev-access", "tpu-dev-komodo", "tpu-dev-pgadmin")))
    assert len(clients) == 3 and PolicyBinding.objects.filter(policy=extra).count() == 3
    for client in clients:
        expected = {"tpu-dev-admission", NAME}
        if client.slug != "tpu-dev-access":
            expected.add(client.slug + "-access")
        bound = PolicyBinding.objects.filter(target=client)
        assert client.policy_engine_mode == "all" and bound.count() == len(expected)
        for name in expected:
            bound.get(policy=policies.get(name=name), enabled=True, negate=False, dry_run=False,
                      failure_result=False, expires=None)
    from authentik.core.models import ApplicationEntitlement
    from data.entitlements import KNOWN, initialize
    existing = set(ApplicationEntitlement.objects.filter(app=app, name__in=KNOWN).values_list("name", flat=True))
    if not existing:
        initialize()
    elif existing != KNOWN:
        raise ValueError("Incomplete entitlements. Review bindings before resuming.")
    extra.expression = RULE
    extra.save(update_fields=["expression"])
