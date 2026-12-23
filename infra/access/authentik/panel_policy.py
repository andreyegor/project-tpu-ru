"""Run inside Authentik. Keep the TPU source, users and original admission policy intact."""
import hashlib
from django.db import transaction
from authentik.core.models import Application
from authentik.policies.expression.models import ExpressionPolicy
from authentik.policies.models import PolicyBinding
from authentik.stages.authenticator_validate.models import AuthenticatorValidateStage

NAME = "tpu-dev-admin-login-totp"
RULE = """
from authentik.events.signals import get_login_event
from authentik.stages.authenticator_totp.models import TOTPDevice

user = request.user
if not user.groups.filter(name="tpu-dev-admins").exists():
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
    assert action in ("install", "check")
    app = Application.objects.select_for_update().get(slug="tpu-dev-access")
    assert app.policy_engine_mode == "all" and app.provider.name == "TPU dev gateway"
    bindings = PolicyBinding.objects.filter(target=app)
    original = bindings.get(order=0, enabled=True, negate=False, dry_run=False, failure_result=False, expires=None)
    admission = ExpressionPolicy.objects.get(pk=original.policy_id, name="tpu-dev-admission")
    assert hashlib.sha256(admission.expression.encode()).hexdigest() == (
        "792cedfad9b3cbd12867ffe9f8fbf303aed2a00aaa706a9f358fe646899fa0e3")
    stage = AuthenticatorValidateStage.objects.get(name="tpu-verify-otp")
    assert stage.device_classes == ["totp"] and stage.last_auth_threshold == "seconds=0"
    assert stage.not_configured_action == "configure"
    if action == "install":
        # An existing rule with different contents requires a separate review.
        extra, created = ExpressionPolicy.objects.get_or_create(name=NAME, defaults={"expression": RULE})
        if created:
            PolicyBinding.objects.create(target=app, policy=extra, order=10, enabled=True,
                                         negate=False, dry_run=False, failure_result=False)
    extra = ExpressionPolicy.objects.get(name=NAME)
    assert extra.expression == RULE and bindings.count() == 2
    assert PolicyBinding.objects.filter(policy=extra).count() == 1
    bindings.get(order=10, policy=extra, enabled=True, negate=False, dry_run=False,
                 failure_result=False, expires=None)
