"""Verify a TPU personal token, issuer identity and API profile with the same Bearer."""
import base64
import hashlib
import json
import os
import re
import secrets
import time
import unicodedata
from urllib.parse import quote, urlencode

import jwt
import requests
from django.conf import settings
from django.core.exceptions import ValidationError
from django.core.validators import validate_email
from django.http import HttpResponseForbidden, HttpResponseRedirect
from django.template import engines
from django.templatetags.static import static
from django.urls import reverse
from django.utils.deprecation import MiddlewareMixin
from structlog.stdlib import get_logger

from authentik.core.models import User
from authentik.sources.oauth.clients.base import BaseOAuthClient
from authentik.sources.oauth.models import OAuthSource, UserOAuthSourceConnection
from authentik.sources.oauth.types.registry import SourceType, registry
from authentik.sources.oauth.views.callback import OAuthCallback
from authentik.sources.oauth.views.redirect import OAuthRedirect


ISSUER = "https://oauth.tpu.ru"
ORIGIN = "https://devproject.red.tpu.ru"
CALLBACK = ORIGIN + "/idp/source/oauth/callback/tpu/"
PROFILE = "https://api.tpu.ru/v2/client/user/auth/info"
SCOPE = "openid profile email"
LOGIN = "tpu-project/personal-v2"
LOG = get_logger()


class Refused(ValueError):
    """Only fixed local labels may cross the journal boundary."""

    def __init__(self, reason, status=0):
        super().__init__("Invalid TPU login")
        self.reason = reason
        self.status = status


def check(condition, reason="invalid"):
    if not condition:
        raise Refused(reason)


def failure(error):
    if isinstance(error, Refused):
        return error.reason
    if isinstance(error, jwt.MissingRequiredClaimError):
        for name in ("iss", "aud", "iat", "exp", "sub", "nonce"):
            if error.claim == name:
                return "missing-" + name
    for kind, reason in (
        (requests.exceptions.SSLError, "tls"), (requests.Timeout, "timeout"),
        (requests.ConnectionError, "connection"), (requests.RequestException, "transport"),
        (jwt.InvalidSignatureError, "signature"), (jwt.InvalidIssuerError, "issuer"),
        (jwt.InvalidAudienceError, "audience"), (jwt.ExpiredSignatureError, "expired"),
        (jwt.ImmatureSignatureError, "not-yet-valid"), (jwt.InvalidIssuedAtError, "issued-at"),
        (jwt.exceptions.InvalidSubjectError, "subject-type"), (jwt.PyJWTError, "jwt"),
        (KeyError, "missing-field"), (TypeError, "field-type"), (ValueError, "format"),
    ):
        if isinstance(error, kind):
            return reason
    return "internal"


def needs_otp(context):
    from authentik.flows.stage import PLAN_CONTEXT_PENDING_USER_IDENTIFIER
    from authentik.stages.authenticator_totp.models import TOTPDevice
    user = context["pending_user"]
    # Authentik reads this optional label only when rendering the challenge.
    # The real pending user and their identifier still drive validation.
    info = context.get("oauth_userinfo") or {}
    if (info.get("directory_name") and info.get("email_verified") is True
            and info.get("issuer") == ISSUER and info["directory_name"] == user.name
            and user.username == "tpu-" + info["id"] and user.attributes.get("tpu_subject") == info["id"]):
        context[PLAN_CONTEXT_PENDING_USER_IDENTIFIER] = user.name
    target = os.environ.get("INITIAL_ADMIN_TPU_USER_ID")
    return bool(user.is_superuser or user.groups.filter(name__in=("tpu-dev-admins", "tpu-dev-developers")).exists()
                or (target and context["oauth_userinfo"]["id"] == target)
                or TOTPDevice.objects.filter(user=user, confirmed=True).exists())


def active_window():
    deadline = os.environ.get("INITIAL_ADMIN_TPU_UNTIL", "")
    return bool(re.fullmatch("[1-9][0-9]{9}", deadline) and 0 < int(deadline) - time.time() <= 1800)


def hash_value(text):
    return base64.urlsafe_b64encode(hashlib.sha256(text.encode("ascii")).digest()).decode().rstrip("=")


def allowed(request, source):
    return (request.method == "GET" and not request.user.is_authenticated and source.enabled
            and source.slug == "tpu" and source.provider_type == "tpu_project"
            and source.user_matching_mode == "identifier" and source.pkce == "S256"
            and source.authorization_code_auth_method == "post_body"
            and source.authorization_url == ISSUER + "/authorize"
            and source.access_token_url == ISSUER + "/access-token"
            and source.profile_url == ISSUER + "/openid-connect/userinfo"
            and request.build_absolute_uri(reverse("authentik_sources_oauth:oauth-client-callback",
                                                   kwargs={"source_slug": "tpu"})) == CALLBACK)


def signed_identity(tokens, jwks, client_id, nonce):
    # A supplied ID token must validate in full. A failed check must never
    # turn into an OAuth-only login, even if introspection was successful.
    header = jwt.get_unverified_header(tokens["id_token"])
    check(header.get("alg") == "RS256" and not header.get("crit"), "algorithm")
    keys = [k for k in jwks["keys"] if k.get("kty") == "RSA" and k.get("alg", "RS256") == "RS256"
            and k.get("use", "sig") == "sig" and k.get("kid") == header.get("kid")]
    check(len(keys) == 1, "signing-key")
    key = jwt.PyJWK.from_dict(keys[0], algorithm="RS256")
    claims = jwt.decode(tokens["id_token"], key, algorithms=["RS256"], issuer=ISSUER,
                        audience=client_id, leeway=20,
                        options={"require": ["iss", "sub", "aud", "iat", "exp", "nonce"]})
    check(isinstance(claims["sub"], str) and 0 < len(claims["sub"]) <= 255, "subject")
    check(isinstance(claims["nonce"], str) and secrets.compare_digest(claims["nonce"], nonce), "nonce")
    check(claims.get("azp", client_id) == client_id, "azp")
    if isinstance(claims["aud"], list) and len(claims["aud"]) > 1:
        check(claims.get("azp") == client_id, "azp")
    if "at_hash" in claims:
        actual = hashlib.sha256(tokens["access_token"].encode("ascii")).digest()[:16]
        check(secrets.compare_digest(claims["at_hash"], base64.urlsafe_b64encode(actual).decode().rstrip("=")),
              "access-hash")
    return claims


def canonical_id(value, reason):
    check(type(value) in (int, str), reason)
    uid = str(value)
    check(re.fullmatch("[1-9][0-9]{0,9}", uid) and int(uid) <= 2147483647, reason)
    return uid


def personal_token(result, client_id):
    """Use TPU's authenticated check-token response, never a browser-supplied token or ID."""
    data = result.get("body")
    check(isinstance(data, dict), "token-response")
    check(result.get("message") == "Valid", "token-not-valid")
    check(result.get("active", True) is True and data.get("active", True) is True, "token-inactive")
    check(data.get("type") == "personal", "token-not-personal")
    check(data.get("client_id") == client_id, "token-client")
    check(data.get("iss", ISSUER) == ISSUER, "issuer")
    if "exp" in data:
        check(type(data["exp"]) is int and time.time() < data["exp"], "expired")
    return canonical_id(data.get("user_id"), "token-user"), data


def directory_address(identity, token, uid, email):
    """TPU's OAuth endpoints bind a corporate account to its primary address.

    This is a local verification against the university directory, not an
    assertion that TPU sent an OIDC email_verified claim or an email challenge.
    """
    check(identity.get("message") == "OK", "user-response")
    check(canonical_id(identity.get("user_id"), "user-id") == uid, "user-id")
    login = identity.get("login")
    username = token.get("username")
    check(isinstance(login, str) and re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,63}", login),
          "user-login")
    check(isinstance(username, str) and username.isascii() and username.lower() == login.lower(),
          "token-login")
    check(email.isascii() and email.lower() == login.lower() + "@tpu.ru", "corporate-email")
    return email.lower()


def directory_name(user):
    """Only data.lichnost from the verified TPU API profile is display material."""
    person = user.get("lichnost")
    if not isinstance(person, dict):
        return None
    parts = []
    for key in ("familiya", "imya", "otchestvo"):
        value = person.get(key)
        if key == "otchestvo" and (value is None or value == ""):
            continue
        if not isinstance(value, str) or not 1 <= len(value) <= 128 or not value.isprintable():
            return None
        part = unicodedata.normalize("NFC", " ".join(value.split()))
        if not part and key == "otchestvo":
            continue
        if not part or not part[0].isalpha() or not part[-1].isalpha():
            return None
        if any(not ch.isalpha() and ch not in " -‐‑'’" for ch in part):
            return None
        parts.append(part)
    name = " ".join(parts)
    return name if len(name) <= 150 else None


class TPUDisplay(MiddlewareMixin):
    """Use the name in the pinned denial page. Do not change request.user or the decision."""

    def process_template_response(self, request, response):
        from authentik.policies.denied import AccessDeniedResponse
        if not isinstance(response, AccessDeniedResponse) or response.template_name != "policies/denied.html":
            return response
        user = request.user
        if (not user.is_authenticated or not user.name or user.attributes.get("tpu_issuer") != ISSUER
                or user.username != "tpu-" + str(user.attributes.get("tpu_subject", ""))):
            return response
        engine = engines["django"]
        original = engine.get_template(response.template_name).template.source
        if hashlib.sha256(original.encode()).hexdigest() == "5b62dfbbeda4382ed9bdcdfa4581e9583ea0a32ec343971248b17438d304a442":
            # Only template tags are substituted. Django still escapes the user's name.
            response.template_name = engine.from_string(original.replace("{{ user.username }}", "{{ user.name }}")
                                                        .replace("trans 'Username'", "trans 'Name'"))
        return response


# The project app imports this module in AppConfig.ready(), before Django loads middleware.
if "data.tpu_source.TPUDisplay" not in settings.MIDDLEWARE:
    settings.MIDDLEWARE.append("data.tpu_source.TPUDisplay")


def verify(identity, profile, owner, token, claims):
    # For both protocols only the API's own data.user_id may identify a
    # project account. Neither a login name nor an OIDC sub is a substitute.
    check(profile.get("code", 200) in (200, "200") and profile.get("success", True) is True, "profile-response")
    user = profile.get("data")
    check(isinstance(user, dict) and "user_id" in user, "missing-profile-id")
    uid = canonical_id(user["user_id"], "profile-id")
    check(uid == owner, "token-owner")
    check(identity.get("iss", ISSUER) == ISSUER, "issuer")
    email = identity.get("email", claims.get("email"))
    check(email is not None, "missing-email")
    check(isinstance(email, str) and 0 < len(email) <= 254 and email == email.strip(), "email")
    try:
        validate_email(email)
    except ValidationError:
        raise Refused("email") from None
    for data in (identity, claims, token, user):
        if "email_verified" in data:
            check(data["email_verified"] is True, "email-unverified")
    check(isinstance(user.get("email"), str) and user["email"].isascii() == email.isascii()
          and user["email"].lower() == email.lower(),
          "profile-email")
    if claims:
        for data in (claims, identity):
            if "user_id" in data:
                check(canonical_id(data["user_id"], "userinfo-id") == uid, "userinfo-id")
        subject = identity.get("sub")
        check(subject is not None, "missing-sub")
        check(isinstance(subject, str) and subject == claims["sub"] and subject == subject.strip()
              and subject.isprintable(), "subject")
        if "email" in claims:
            check(isinstance(claims["email"], str) and claims["email"].lower() == email.lower(), "email-mismatch")
        check(any(d.get("email_verified") is True and d.get("email") for d in (identity, claims)),
              "missing-email-verification")
        proof = "oidc"
    else:
        email = directory_address(identity, token, uid, email)
        # Namespace the local OAuth subject in the existing binding field.
        # Never accept an unverified sub from the OAuth user endpoint.
        subject = "oauth:user:" + uid
        proof = "tpu-directory"
    return {"id": uid, "data": {"user_id": uid}, "email": email, "email_verified": True,
            "directory_name": directory_name(user),
            "issuer": ISSUER, "oidc_sub": subject, "verified_at": time.time(),
            "method": "oidc" if claims else "personal", "email_proof": proof}


class TPURedirect(OAuthRedirect):
    def dispatch(self, request, *args, **kwargs):
        source = OAuthSource.objects.get(slug=kwargs["source_slug"])
        if not allowed(request, source):
            return HttpResponseForbidden("Use a new TPU login session.")
        state, nonce, verifier = (secrets.token_urlsafe(48) for _ in range(3))
        request.session[LOGIN] = {"issued": int(time.time()), "state": state, "nonce": nonce,
                                  "verifier": verifier, "source": source.pk.hex}
        return HttpResponseRedirect(ISSUER + "/authorize?" + urlencode({
            "response_type": "code", "scope": SCOPE, "state": state, "nonce": nonce,
            "code_challenge_method": "S256", "code_challenge": hash_value(verifier),
            "client_id": source.consumer_key, "redirect_uri": CALLBACK,
        }, quote_via=quote))


def unique_object(pairs):
    data = dict(pairs)
    check(len(data) == len(pairs), "duplicate-field")
    return data


def provider_error(data):
    # Never copy provider strings, request URLs or exception text to the log.
    code = data.get("error")
    if code in ("invalid_request", "invalid_grant"):
        detail = data.get("error_description")
        if isinstance(detail, str):
            for key, hints in (
                ("pkce", ("code_verifier", "code verifier", "code challenge", "pkce")),
                ("redirect", ("redirect_uri", "redirect uri")),
                ("state", ("state parameter", "`state`")),
                ("scope", ("scope",)), ("address", ("ip address", "trusted zone")),
                ("expired", ("expired",)), ("code", ("authorization code",)),
            ):
                if any(h in detail.lower() for h in hints):
                    return code + "-" + key
    if code in ("invalid_request", "invalid_grant", "invalid_client", "unauthorized_client",
                "unsupported_grant_type", "invalid_scope", "invalid_token", "insufficient_scope",
                "access_denied", "server_error", "temporarily_unavailable"):
        return code
    return "provider-error" if "error" in data else "http"


def body(session, url, **kwargs):
    # Authenticate each endpoint exclusively with its intended credentials.
    session.cookies.clear()
    with session.request("POST" if "data" in kwargs else "GET", url, stream=True,
                         timeout=(4, 10), allow_redirects=False, **kwargs) as response:
        status = response.status_code
        if 300 <= status < 400:
            raise Refused("redirect", status)
        content = bytearray()
        for chunk in response.iter_content(16384):
            content.extend(chunk)
            if len(content) >= 256 * 1024:
                raise Refused("oversize", status)
        try:
            data = json.loads(content, object_pairs_hook=unique_object)
        except (json.JSONDecodeError, UnicodeError):
            raise Refused("not-json", status) from None
        if not isinstance(data, dict):
            raise Refused("not-object", status)
        if status != 200 or "error" in data:
            raise Refused(provider_error(data), status)
        return data


def exchange(client, source, login, code):
    # TPU documents state in the second leg too. Only send the value from
    # the consumed server session, after matching the callback exactly.
    reply = body(client, ISSUER + "/access-token", data={
        "grant_type": "authorization_code", "client_id": source.consumer_key,
        "client_secret": source.consumer_secret, "redirect_uri": CALLBACK,
        "code": code, "code_verifier": login["verifier"], "state": login["state"], "scope": SCOPE,
    })
    if not isinstance(reply.get("token_type"), str) or reply["token_type"].lower() != "bearer":
        raise Refused("token-type" if "token_type" in reply else "missing-token-type", 200)
    if not isinstance(reply.get("access_token"), str) or not re.fullmatch(r"[A-Za-z0-9._~+/-]+=*",
                                                                         reply["access_token"]):
        raise Refused("access-token", 200)
    if "id_token" in reply and (not isinstance(reply["id_token"], str) or not reply["id_token"]):
        raise Refused("missing-id-token", 200)
    return reply


class TPUClient(BaseOAuthClient):
    def get_access_token(self, **kwargs):
        step = "state"
        try:
            request = self.request
            login = request.session.pop(LOGIN, {})
            check(allowed(request, self.source) and login.get("source") == self.source.pk.hex, "session")
            check(0 <= time.time() - login["issued"] <= 600, "expired")
            check("error" not in request.GET, "authorization-error")
            check("iss" not in request.GET or request.GET.getlist("iss") == [ISSUER], "issuer")
            check(all(len(request.GET.getlist(k)) == 1 for k in ("state", "code")), "callback-fields")
            check(secrets.compare_digest(login["state"], request.GET["state"]) and request.GET["code"], "state")
            step = "exchange"
            with requests.Session() as client:
                client.trust_env = False
                client.headers["Accept"] = "application/json"
                reply = exchange(client, self.source, login, request.GET["code"])
                headers = {"Authorization": "Bearer " + reply["access_token"]}
                step = "token-check"
                owner, token = personal_token(body(client, ISSUER + "/check-token", headers=headers),
                                              self.source.consumer_key)
                claims = {}
                if "id_token" in reply:
                    step = "signing-keys"
                    keys = body(client, ISSUER + "/certificates/jwks")
                    step = "identity"
                    claims = signed_identity(reply, keys, self.source.consumer_key, login["nonce"])
                    step = "userinfo"
                    identity = body(client, ISSUER + "/openid-connect/userinfo", headers=headers)
                else:
                    step = "user"
                    identity = body(client, ISSUER + "/user", headers=headers)
                if "nonce" in identity:
                    check(isinstance(identity["nonce"], str)
                          and secrets.compare_digest(identity["nonce"], login["nonce"]), "nonce")
                step = "profile"
                profile = body(client, PROFILE, params={"suppress_response_code": "0"},
                               headers={**headers, "apiKey": os.environ["TPU_PROFILE_API_KEY"]})
            step = "identity"
            self.verified = verify(identity, profile, owner, token, claims)
            step = "binding"
            info = self.verified
            links = list(UserOAuthSourceConnection.objects.select_related("user").filter(
                source=self.source, identifier=info["id"])[:2])
            check(len(links) <= 1)
            if links:
                user = links[0].user
                check(user.is_active and user.attributes.get("tpu_issuer") == ISSUER
                      and user.attributes.get("tpu_oidc_sub") == info["oidc_sub"]
                      and user.attributes.get("tpu_method", "oidc") == info["method"]
                      and user.attributes.get("tpu_subject") == info["id"]
                      and user.email == user.attributes.get("email_verified_address") == info["email"]
                      and User.objects.filter(attributes__tpu_issuer=ISSUER,
                                              attributes__tpu_oidc_sub=info["oidc_sub"]).count() == 1
                       and UserOAuthSourceConnection.objects.filter(source=self.source, user=user).count() == 1)
                preferences = user.attributes.get("settings", {})
                navbar = preferences.get("navbar", {}) if isinstance(preferences, dict) else None
                info["set_display"] = isinstance(navbar, dict) and "userDisplay" not in navbar
            else:
                check(not User.objects.filter(attributes__tpu_issuer=ISSUER,
                                              attributes__tpu_oidc_sub=info["oidc_sub"]).exists())
            # FlowPlan.to_redirect copies GET parameters into its response.
            request.GET = request.GET.copy()
            request.GET.clear()
            request.META["QUERY_STRING"] = ""
            # Authentik must not store the TPU bearer or refresh token.
            return {}
        except Exception as error:
            LOG.warning("TPU identity verification refused", step=step, reason=failure(error),
                        status=error.status if isinstance(error, Refused) else 0)
            return None

    def get_profile_info(self, token):
        return self.verified


class TPUCallback(OAuthCallback):
    client_class = TPUClient

    def handle_login_failure(self, reason):
        return HttpResponseForbidden("TPU identity could not be verified. Start a new sign-in.")


@registry.register()
class TPUSource(SourceType):
    name = "tpu_project"
    verbose_name = "TPU (personal OAuth with verified API profile)"
    callback_view = TPUCallback
    redirect_view = TPURedirect
    authorization_url = ISSUER + "/authorize"
    access_token_url = ISSUER + "/access-token"
    profile_url = ISSUER + "/openid-connect/userinfo"
    pkce = "S256"

    def icon_url(self):
        return static("authentik/sources/openidconnect/light.svg")

    def get_base_user_properties(self, info, **kwargs):
        check(info["id"] == info["data"]["user_id"] and info["email_verified"] is True)
        properties = {"username": "tpu-" + info["id"], "name": info.get("directory_name") or "TPU " + info["id"],
                      "email": info["email"],
                      "attributes": {"tpu_subject": info["id"], "tpu_issuer": ISSUER, "tpu_method": info["method"],
                                     "tpu_email_proof": info["email_proof"],
                                     "tpu_oidc_sub": info["oidc_sub"], "email_verified_address": info["email"]}}
        if info.get("directory_name") and info.get("set_display", True):
            # UserWriteStage supports setting one nested key without replacing other UI settings.
            properties["attributes.settings.navbar.userDisplay"] = "name"
        return properties
