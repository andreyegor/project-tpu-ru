"""One grant per Authentik database, never a membership synchronization rule."""
import os
import re
import time
from uuid import UUID

from django.db import transaction

from authentik.core.models import AuthenticatedSession, Group, User, UserTypes
from authentik.core.sources.stage import PLAN_CONTEXT_SOURCES_CONNECTION
from authentik.events.signals import get_login_event
from authentik.flows.stage import StageView
from authentik.sources.oauth.models import OAuthSource, UserOAuthSourceConnection
from authentik.stages.authenticator_totp.models import TOTPDevice
from data.tpu_source import ISSUER, active_window

MARKER_ID = UUID("37ebcb2d-c409-438c-8778-f2d573cc5d72")
MARKER_NAME = "tpu-initial-admin-granted"


def matches(context, user, session):
    """Require the server-side TPU profile of THIS login, not a local ID or sub alone."""
    target = os.environ.get("INITIAL_ADMIN_TPU_USER_ID", "")
    if not active_window() or not re.fullmatch(r"[1-9][0-9]{0,9}", target) or int(target) > 2147483647:
        return False
    if context.get("is_sso") is not True or any(
        key in context for key in ("is_restored", "user_switch_add_user",
                                   "user_switch_from_user", "user_switch_target_session")
    ):
        return False
    if "authentik/impersonate/user" in session or "authentik/impersonate/original_user" in session:
        return False
    source = context.get("source")
    link = context.get(PLAN_CONTEXT_SOURCES_CONNECTION)
    if not (isinstance(source, OAuthSource) and source.enabled and source.slug == "tpu"
            and source.provider_type == "tpu_project" and source.pkce == "S256"
            and source.user_matching_mode == "identifier"
            and isinstance(link, UserOAuthSourceConnection) and link.source_id == source.pk
            and link.identifier == target and link.user_id in (None, user.pk)):
        return False
    profile = context.get("oauth_userinfo")
    data = profile.get("data") if isinstance(profile, dict) else None
    tpu_id = data.get("user_id") if isinstance(data, dict) else None
    return (type(tpu_id) in (str, int) and str(tpu_id) == target
            and user.pk is not None and user.is_active
            and user.type in (UserTypes.INTERNAL, UserTypes.EXTERNAL)
            and user.pk == getattr(context.get("pending_user"), "pk", None))


def already_granted():
    return Group.objects.filter(pk=MARKER_ID).exists()


@transaction.atomic
def grant_once(user_id, source_id, identifier, session_key, profile, method):
    # Serialize grants even across multiple server processes. An unrelated or
    # ambiguous connection must never be treated as proof of TPU identity.
    source = OAuthSource.objects.select_for_update().get(
        pk=source_id, slug="tpu", enabled=True, user_matching_mode="identifier",
        provider_type="tpu_project", pkce="S256",
    )
    if already_granted():
        return
    links = list(UserOAuthSourceConnection.objects.select_for_update().filter(
        source=source, identifier=identifier
    )[:2])
    if len(links) != 1 or links[0].user_id != user_id:
        return
    user = User.objects.select_for_update().get(
        pk=user_id, is_active=True, type__in=(UserTypes.INTERNAL, UserTypes.EXTERNAL)
    )
    if (user.attributes.get("tpu_subject") != identifier or not user.email
            or user.attributes.get("email_verified_address") != user.email):
        return
    verified = profile.get("verified_at")
    if (not active_window() or os.environ.get("INITIAL_ADMIN_TPU_USER_ID") != identifier
            or type(verified) not in (int, float) or not 0 <= time.time() - verified <= 900
            or profile.get("id") != identifier
            or profile.get("email_verified") is not True or user.email != profile.get("email")
            or profile.get("issuer") != ISSUER or user.attributes.get("tpu_issuer") != ISSUER
            or not profile.get("oidc_sub") or user.attributes.get("tpu_oidc_sub") != profile["oidc_sub"]
            or not session_key or UserOAuthSourceConnection.objects.filter(user=user, source=source).count() != 1):
        return
    devices = list(TOTPDevice.objects.select_for_update().filter(user=user, confirmed=True))
    if len(devices) != 1 or devices[0].last_t < 0:
        return
    # A newly configured and used TOTP device can complete the first MFA flow
    # before Authentik emits auth_mfa. Existing devices require a fresh MFA event.
    if method != "auth_mfa" and devices[0].created.timestamp() < verified:
        return
    admin = Group.objects.select_for_update().get(name="authentik Admins", is_superuser=True)
    team = Group.objects.select_for_update().get(name="tpu-dev-admins", is_superuser=False)
    if team.parents.exists() or team.roles.exists():
        return
    # An empty non-privileged group is a durable, unique marker independent of
    # the user's memberships. On any failure both writes roll back together.
    _, created = Group.objects.get_or_create(
        pk=MARKER_ID, defaults={"name": MARKER_NAME, "is_superuser": False}
    )
    if created:
        # A newly enrolled external user cannot open Authentik's admin UI.
        if user.type == UserTypes.EXTERNAL:
            user.type = UserTypes.INTERNAL
            user.save(update_fields=["type"])
        AuthenticatedSession.objects.filter(user=user).exclude(session_id=session_key).delete()
        user.groups.add(admin, team)


class BootstrapStage(StageView):
    """Complete the initial TPU grant only in the authenticated source flow."""

    def dispatch(self, request):
        stage = self.executor.current_stage
        context = self.executor.plan.context
        event = get_login_event(request)
        source = (event.context.get("source") or {}) if event else {}
        if (event and event.action == "login" and not event.context.get("is_user_switch")
                and not ({"on_behalf_of", "authenticated_as"} & event.user.keys())
                and event.user.get("pk") == request.user.pk == stage.login_user_id
                and source.get("model_name") == "oauthsource"
                and source.get("pk") == stage.login_source_id.hex
                and matches(context, request.user, request.session)
                and context["source"].pk == stage.login_source_id):
            grant_once(request.user.pk, stage.login_source_id,
                       context[PLAN_CONTEXT_SOURCES_CONNECTION].identifier, request.session.session_key,
                       context["oauth_userinfo"], event.context.get("auth_method"))
        return self.executor.stage_ok()
