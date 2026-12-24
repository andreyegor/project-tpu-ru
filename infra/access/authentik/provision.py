"""Executed in the pinned Authentik environment; values are supplied only on stdin."""
import json
import os
import sys

if __name__ == "__main__":
    if not __debug__:
        raise SystemExit("Provisioning requires Python checks enabled")
    import django
    os.environ.setdefault("DJANGO_SETTINGS_MODULE", "authentik.root.settings")
    django.setup()

from django.db import transaction
from django.urls import reverse
from authentik.admin.models import SystemSettings
from authentik.core.apps import AppAccessWithoutBindings, Setup
from authentik.core.models import Application, Group, User
from authentik.crypto.models import CertificateKeyPair
from authentik.flows.models import Flow, FlowStageBinding
from authentik.policies.expression.models import ExpressionPolicy
from authentik.policies.models import PolicyBinding
from authentik.providers.oauth2.models import OAuth2Provider, ScopeMapping
from authentik.sources.oauth.models import OAuthSource
from authentik.sources.oauth.types.registry import registry
from authentik.stages.authenticator_totp.models import AuthenticatorTOTPStage
from authentik.stages.authenticator_validate.models import AuthenticatorValidateStage
from authentik.stages.identification.models import IdentificationStage
from authentik.stages.password.models import PasswordDevice
from authentik.stages.user_login.models import UserLoginStage
from authentik.stages.user_write.models import UserWriteStage
from data.tpu_source import CALLBACK, ORIGIN, TPUSource
from data.panel_policy import configure


def one(model, name, **fields):
    return model.objects.update_or_create(name=name, defaults=fields)[0]


def policy(target, rule, failure=False):
    PolicyBinding.objects.update_or_create(target=target, policy=rule, defaults={
        "order": 0, "failure_result": failure, "enabled": True, "negate": False, "dry_run": False,
    })
    if not isinstance(target, Application):
        assert PolicyBinding.objects.filter(target=target).count() == 1


def flow(slug, designation, title):
    return Flow.objects.update_or_create(slug=slug, defaults=dict(
        name=title, title=title, designation=designation, authentication="require_unauthenticated",
        policy_engine_mode="all"))[0]


def binding(target, stage, number):
    return FlowStageBinding.objects.update_or_create(target=target, order=number, defaults={
        "stage": stage, "evaluate_on_plan": False, "re_evaluate_policies": True, "policy_engine_mode": "all"
    })[0]


@transaction.atomic
def provision(values):
    assert registry.find_type("tpu_project") is TPUSource
    assert ORIGIN + reverse("authentik_sources_oauth:oauth-client-callback",
                            kwargs={"source_slug": "tpu"}) == CALLBACK
    settings = SystemSettings.objects.get(pk=True)
    settings.base_url = ORIGIN + "/idp"
    settings.save(update_fields=["base_url"])
    admin = User.objects.select_for_update().get(username="akadmin")
    if not admin.has_usable_password():
        PasswordDevice.set_password(admin, values["emergency"])
        admin.refresh_from_db()
    assert admin.has_usable_password() and admin.is_superuser
    assert Group.objects.filter(name__in=["tpu-dev-" + name for name in
                                         ("admins", "developers", "testers", "analysts")],
                                is_superuser=False).count() == 4
    sign_in = flow("tpu-sign-in", "authentication", "Вход через ТПУ")
    auth = flow("tpu-source-auth", "authentication", "Вход в проект ТПУ")
    enroll = flow("tpu-source-enroll", "enrollment", "Подключение учётной записи ТПУ")
    source = OAuthSource.objects.update_or_create(slug="tpu", defaults=dict(
        name="ТПУ", provider_type="tpu_project", promoted=True, enabled=True, pkce="S256",
        consumer_key=values["client_id"], consumer_secret=values["client_secret"],
        authorization_code_auth_method="post_body", user_matching_mode="identifier",
        group_matching_mode="identifier", authentication_flow=auth, enrollment_flow=enroll,
        authorization_url=TPUSource.authorization_url, access_token_url=TPUSource.access_token_url,
        profile_url=TPUSource.profile_url, user_path_template="tpu/users",
    ))[0]
    source.user_property_mappings.clear()
    source.group_property_mappings.clear()
    identify = one(IdentificationStage, "tpu-only", user_fields=[], password_stage=None,
                   enrollment_flow=None, recovery_flow=None, webauthn_stage=None)
    identify.sources.set([source])
    binding(sign_in, identify, 10)
    write = one(UserWriteStage, "tpu-new-user", user_type="external", user_creation_mode="always_create",
                create_users_group=None, create_users_as_inactive=False)
    update = one(UserWriteStage, "tpu-update-user", user_creation_mode="never_create", create_users_group=None)
    login = one(UserLoginStage, "tpu-complete-login", session_duration="hours=8", remember_me_offset="seconds=0")
    otp = AuthenticatorTOTPStage.objects.get(name="default-authenticator-totp-setup")
    mfa = one(AuthenticatorValidateStage, "tpu-verify-otp", device_classes=["totp"],
              not_configured_action="configure", last_auth_threshold="seconds=0")
    mfa.configuration_stages.set([otp])
    # Emergency local authentication is additionally restricted to the tunnel.
    emergency = AuthenticatorValidateStage.objects.get(name="default-authentication-mfa-validation")
    emergency.not_configured_action = "configure"
    emergency.configuration_stages.set([otp])
    emergency.save()
    upstream = one(ExpressionPolicy, "tpu-source-only", expression="""
source = context.get("source")
info = context.get("oauth_userinfo") or {}
return bool(ak_is_sso_flow and source and source.slug == "tpu" and source.enabled
            and info.get("email_verified") is True and info.get("id")
            and info.get("data", {}).get("user_id") == info.get("id"))
""".strip())
    # No ID from the browser or policy is sufficient for bootstrap.
    mandatory_otp = one(ExpressionPolicy, "tpu-privileged-otp", expression="""
from data.tpu_source import needs_otp
return needs_otp(request.context["flow_plan"].context)
""".strip())
    for target, writer in ((enroll, write), (auth, update)):
        policy(target, upstream)
        binding(target, writer, 10)
        policy(binding(target, mfa, 20), mandatory_otp, failure=True)
        binding(target, login, 30)
        assert FlowStageBinding.objects.filter(target=target).count() == 3
    client = one(OAuth2Provider, "TPU dev gateway",
                 client_type="confidential", client_id=values["gateway_id"],
                 client_secret=values["gateway_secret"], authentication_flow=sign_in,
                 authorization_flow=Flow.objects.get(slug="default-provider-authorization-implicit-consent"),
                 invalidation_flow=Flow.objects.get(slug="default-provider-invalidation-flow"),
                 issuer_mode="per_provider", grant_types=["authorization_code"],
                 signing_key=CertificateKeyPair.objects.get(name="authentik Self-signed Certificate"),
                 include_claims_in_id_token=True, access_token_validity="minutes=15",
                 _redirect_uris=[dict(matching_mode="strict", url=ORIGIN + "/oauth2/callback",
                                      redirect_uri_type="authorization")])
    client.property_mappings.set([
        ScopeMapping.objects.get(managed="goauthentik.io/providers/oauth2/scope-openid"),
        ScopeMapping.objects.get(name="tpu-dev-profile"), ScopeMapping.objects.get(name="tpu-dev-email")])
    application, created = Application.objects.update_or_create(slug="tpu-dev-access", defaults=dict(
        name="Проекты ТПУ · Dev", provider=client, policy_engine_mode="all"))
    if created:
        from data.entitlements import initialize
        initialize()
    policy(application, ExpressionPolicy.objects.get(name="tpu-dev-admission"))
    # Publish both required bindings in a single transaction, including on re-runs.
    configure("install")
    assert client.jwt_alg == "RS256" and len(client.authorization_redirect_uris) == 1
    AppAccessWithoutBindings.set(False)
    Setup.set(True)


if __name__ == "__main__":
    try:
        if sys.argv[1:] == ["--check"]:
            configure("check")
        elif sys.argv[1:] == ["--upgrade-entitlements"]:
            configure("upgrade-entitlements")
        elif len(sys.argv) == 1:
            values = json.load(sys.stdin)
            if set(values) != {"client_id", "client_secret", "gateway_id", "gateway_secret", "emergency"}:
                raise ValueError("Invalid registration fields")
            if not all(isinstance(value, str) and value.strip() for value in values.values()):
                raise ValueError("Empty registration field")
            provision(values)
        else:
            raise SystemExit("Usage: python -m data.provision [--check | --upgrade-entitlements]")
    except Exception as error:
        # Never pass OAuth credentials or raw model errors into shell logs.
        raise SystemExit("TPU configuration failed: " + type(error).__name__) from None
    print("TPU application and panel MFA policies verified")
