"""Run inside Authentik. Keep the TPU source, users and original admission policy intact."""
import hashlib
from django.db import transaction
from authentik.core.models import Application
from authentik.policies.expression.models import ExpressionPolicy
from authentik.policies.models import PolicyBinding
from authentik.stages.authenticator_validate.models import AuthenticatorValidateStage

NAME = "tpu-dev-admin-login-totp"
ADMIN_ONLY_SHA256 = "135b920356fd0e591cc9ea2e5a62522e96d14ccd5755485bf439686b5adf8657"
RULE = """
from authentik.events.signals import get_login_event
from authentik.stages.authenticator_totp.models import TOTPDevice

user = request.user
if not user.groups.filter(name__in=("tpu-dev-admins", "tpu-dev-developers")).exists():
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
    if not __debug__ or action not in ("install", "check", "upgrade-panel-mfa"):
        raise ValueError("Invalid policy operation or disabled checks")
    app = Application.objects.select_for_update().get(slug="tpu-dev-access")
    assert app.policy_engine_mode == "all" and app.provider.name == "TPU dev gateway"
    bindings = PolicyBinding.objects.select_for_update().filter(target=app)
    original = bindings.get(order=0, enabled=True, negate=False, dry_run=False, failure_result=False, expires=None)
    policies = ExpressionPolicy.objects.select_for_update()
    admission = policies.get(pk=original.policy_id, name="tpu-dev-admission")
    assert hashlib.sha256(admission.expression.encode()).hexdigest() == (
        "792cedfad9b3cbd12867ffe9f8fbf303aed2a00aaa706a9f358fe646899fa0e3")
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
    # Existing bindings on other OIDC clients must be reviewed before a policy upgrade.
    assert PolicyBinding.objects.filter(policy=extra).count() == 1
    if action != "upgrade-panel-mfa" or hashlib.sha256(extra.expression.encode()).hexdigest() != ADMIN_ONLY_SHA256:
        raise ValueError("Review the existing panel MFA policy")
    extra.expression = RULE
    extra.save(update_fields=["expression"])
