"""Contract test with Django models standing in for Authentik, on a private PostgreSQL socket."""
import ast
import os
import re
import subprocess
import sys
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from textwrap import indent
from types import ModuleType, SimpleNamespace as Record
from unittest import TestCase
from unittest.mock import patch
from uuid import uuid4

import django
import yaml
from django.conf import settings
from django.db import connection, connections, models

MODULES = Path(__file__).resolve().parents[1] / "authentik"
TARGET = "2147483647"  # synthetic Int boundary, never read operator credentials


def stub(path, **values):
    module = ModuleType(path)
    vars(module).update(values)
    sys.modules[path] = module


def panel_membership(admission, otp):
    """Run eligible() against temporary relations on the same disposable socket."""
    tree = ast.parse((MODULES.parents[1] / "ops/release/panel_sso.py").read_text())
    functions = [n for n in tree.body if isinstance(n, ast.FunctionDef) and n.name in ("valid", "eligible")]
    test = TestCase()
    with connection.connection.cursor() as cur:
        cur.execute("""
CREATE TEMP VIEW authentik_core_application AS SELECT 'tpu-dev-access' AS slug, 1 AS policybindingmodel_ptr_id;
CREATE TEMP VIEW authentik_policies_policybindingmodel AS SELECT 1 AS pbm_uuid, 'all' AS policy_engine_mode;
CREATE TEMP VIEW authentik_policies_policybinding AS
  SELECT 1 AS target_id, id AS policy_id, id AS "order", true AS enabled, false AS negate,
         false AS failure_result, false AS dry_run, NULL::timestamp AS expires FROM (VALUES (0),(10)) AS p(id);
CREATE TEMP VIEW authentik_policies_policy(policy_uuid,name) AS
  VALUES (0,'tpu-dev-admission'),(10,'tpu-dev-admin-login-totp');
CREATE TEMP TABLE authentik_policies_expression_expressionpolicy(policy_ptr_id int, expression text);
CREATE TEMP TABLE authentik_core_group(group_uuid int, name text, is_superuser bool);
INSERT INTO authentik_core_group VALUES (1,'tpu-dev-admins',false),(2,'tpu-dev-developers',false),
                                       (3,'tpu-dev-testers',false);
CREATE TEMP VIEW authentik_core_user_groups(user_id,group_id) AS
  VALUES (1,1),(2,2),(3,1),(3,2),(4,2),(5,3),(6,2),(7,2),(8,1);
CREATE TEMP VIEW authentik_core_user AS
  SELECT id, 'tpu-' || id AS username, id <> 4 AS is_active, 'trial@example.invalid' AS email,
         jsonb_build_object('tpu_issuer','https://oauth.tpu.ru','tpu_subject',id::text,'tpu_oidc_sub','test-' || id,
                            'email_verified_address','trial@example.invalid') AS attributes
  FROM generate_series(1,8) AS people(id);
CREATE TEMP VIEW authentik_core_usersourceconnection AS
  SELECT id AS user_id, 1 AS source_id, id::text AS identifier FROM authentik_core_user;
CREATE TEMP VIEW authentik_core_source AS
  SELECT 1 AS policybindingmodel_ptr_id, 'tpu' AS slug, true AS enabled, 'identifier' AS user_matching_mode;
CREATE TEMP VIEW authentik_sources_oauth_oauthsource AS
  SELECT 1 AS source_ptr_id, 'tpu_project' AS provider_type, 'S256' AS pkce;
CREATE TEMP VIEW authentik_stages_authenticator_totp_totpdevice AS
  SELECT id AS user_id, id <> 7 AS confirmed, CASE WHEN id=8 THEN -1 ELSE 42 END AS last_t
  FROM authentik_core_user WHERE id <> 6;
""")
        cur.execute("INSERT INTO authentik_policies_expression_expressionpolicy VALUES (0,%s),(10,%s)",
                    (admission, otp))

        def query(*args, data):
            # Preserve the read-only transaction and both result sets of the psql script.
            cur.execute(data)
            rows = []
            while True:
                if cur.description:
                    rows.extend(value for value, in cur.fetchall())
                if not cur.nextset():
                    return "\n".join(rows)

        scope = dict(os=Record(geteuid=lambda: 0), re=re, c=Record(run=query, require=test.assertTrue))
        exec(compile(ast.Module(body=functions, type_ignores=[]), "panel_sso.py", "exec"), scope)
        eligible = scope["eligible"]
        # 3 has both grants. Inactive, tester, absent, unconfirmed and unused OTP are rejected.
        assert eligible() == ({"1", "3"}, {"2", "3"})
        cur.execute("UPDATE authentik_core_group SET is_superuser=true WHERE group_uuid=2")
        assert eligible() == ({"1", "3"}, set())
        for key in (0, 10):
            cur.execute("UPDATE authentik_policies_expression_expressionpolicy "
                        "SET expression=expression || ' ' WHERE policy_ptr_id=%s", (key,))
            with test.assertRaisesRegex(AssertionError, "gateway MFA policy"):
                eligible()
            cur.execute("UPDATE authentik_policies_expression_expressionpolicy SET expression=rtrim(expression)")
    print("Panel SQL: independent grants, account status, TOTP and policy pins OK")


def exercise(directory):
    settings.configure(
        INSTALLED_APPS=["django.contrib.contenttypes"],
        DATABASES={"default": {"ENGINE": "django.db.backends.postgresql", "HOST": directory,
                               "NAME": "postgres", "USER": "bootstrap_test"}},
    )
    django.setup()

    class Base(models.Model):
        class Meta:
            abstract = True
            app_label = "contenttypes"

    class Group(Base):
        id = models.UUIDField(primary_key=True, default=uuid4)
        name = models.TextField(unique=True)
        is_superuser = models.BooleanField(default=False)
        parents = models.ManyToManyField("self")
        roles = models.ManyToManyField("self", related_name="+", symmetrical=False)

    class User(Base):
        type = models.TextField(default="external")
        email = models.TextField(default="test@example.invalid")
        groups = models.ManyToManyField(Group)
        attributes = models.JSONField()
        is_active = models.BooleanField(default=True)

    class Source(Base):
        id = models.UUIDField(primary_key=True, default=uuid4)
        slug = models.TextField(default="tpu")
        enabled = models.BooleanField(default=True)
        user_matching_mode = models.TextField(default="identifier")
        provider_type = models.TextField(default="tpu_project")
        pkce = models.TextField(default="S256")

    class Link(Base):
        identifier = models.TextField()
        source = models.ForeignKey(Source, on_delete=models.CASCADE)
        user = models.ForeignKey(User, on_delete=models.CASCADE)

    class TOTPDevice(Base):
        user = models.ForeignKey(User, on_delete=models.CASCADE)
        confirmed = models.BooleanField(default=True)
        last_t = models.IntegerField(default=-1)
        created = models.DateTimeField(auto_now_add=True)

    class AuthenticatedSession(Base):
        user = models.ForeignKey(User, on_delete=models.CASCADE)
        session_id = models.TextField(unique=True)

    with connection.schema_editor() as editor:
        for cls in (Group, User, Source, Link, TOTPDevice, AuthenticatedSession):
            editor.create_model(cls)
    stub("authentik.stages.authenticator_totp.models", TOTPDevice=TOTPDevice)
    stub("authentik.core.models", Group=Group, User=User, AuthenticatedSession=AuthenticatedSession,
         UserTypes=Record(INTERNAL="internal", EXTERNAL="external"))
    stub("authentik.core.sources.stage", PLAN_CONTEXT_SOURCES_CONNECTION="link")
    stub("authentik.events.signals", get_login_event=lambda request: request.event)
    stub("authentik.flows.stage", StageView=object)
    stub("authentik.flows.models", in_memory_stage=lambda view, **kwargs: Record(view=view, **kwargs))
    stub("authentik.flows.views.executor", SESSION_KEY_PLAN="plan")
    stub("authentik.sources.oauth.models", OAuthSource=Source, UserOAuthSourceConnection=Link)
    # Exercise the actual deadline check without loading the upstream OAuth client.
    tree = ast.parse((MODULES / "tpu_source.py").read_text())
    window = next(n for n in tree.body if isinstance(n, ast.FunctionDef) and n.name == "active_window")
    scope = dict(os=os, time=time, re=re)
    exec(compile(ast.Module(body=[window], type_ignores=[]), "active_window", "exec"), scope)
    issuer = "https://issuer.invalid"
    stub("data.tpu_source", ISSUER=issuer, active_window=scope["active_window"])
    os.environ["INITIAL_ADMIN_TPU_USER_ID"] = TARGET
    os.environ["INITIAL_ADMIN_TPU_UNTIL"] = str(int(time.time()) + 1200)
    sys.path.insert(0, str(MODULES))
    import tpu_bootstrap as hook
    import user_settings
    sys.modules["data.tpu_bootstrap"] = hook

    source = Source.objects.create()
    user = User.objects.create(attributes={"tpu_subject": TARGET, "email_verified_address": "test@example.invalid",
                                           "tpu_issuer": issuer, "tpu_oidc_sub": "subject"})
    profile = dict(id=TARGET, data={"user_id": TARGET}, verified_at=time.time(), email=user.email,
                   email_verified=True, issuer=issuer, oidc_sub="subject")
    link = Link(source=source, identifier=TARGET)
    ctx = dict(is_sso=True, source=source, pending_user=user, link=link,
               oauth_userinfo=profile)
    event = Record(action="login", user={"pk": user.pk},
                   context={"source": {"pk": source.pk.hex, "model_name": "oauthsource"}})
    stages = []
    plan = Record(context=ctx, append_stage=stages.append)
    class Session(dict):
        session_key = "current"

    request = Record(user=user, session=Session(plan=plan), event=event)
    for deadline in ("", "never", "0", str(int(time.time()) - 1), str(int(time.time()) + 3600)):
        with patch.dict(os.environ, INITIAL_ADMIN_TPU_UNTIL=deadline):
            assert not hook.matches(ctx, user, {})
    for invalid in ("", "0", "-1", "1.5", " 1", "01", "2147483648", "1"):
        with patch.dict(os.environ, INITIAL_ADMIN_TPU_USER_ID=invalid):
            assert not hook.matches(ctx, user, {})
    for info in (None, {}, {"sub": TARGET}, {"data": {"user_id": True}}, {"data": {"user_id": 1}}):
        assert not hook.matches(dict(ctx, oauth_userinfo=info), user, {})
    assert not hook.matches(ctx, user, {"authentik/impersonate/user": user})
    assert not hook.matches(dict(ctx, is_restored=True), user, {})
    assert not hook.matches(dict(ctx, source=Source(pk=source.pk, slug="other")), user, {})
    assert not hook.matches(dict(ctx, source=Source(pk=source.pk, user_matching_mode="email_link")), user, {})
    for attrs in ({"provider_type": "oidc"}, {"pkce": ""}):
        assert not hook.matches(dict(ctx, source=Source(pk=source.pk, **attrs)), user, {})
    user_settings._on_tpu_login(None, request, user)
    stage, = stages
    assert not hook.already_granted()
    link.user = user
    link.save()
    view = stage.view()
    view.executor = Record(current_stage=stage, plan=plan, stage_ok=lambda: True)
    Group.objects.create(name="authentik Admins", is_superuser=True)
    team = Group.objects.create(name="tpu-dev-admins")
    with patch.dict(event.context, is_user_switch=True):
        assert view.dispatch(request) and not hook.already_granted()
    # No device, an unconfirmed device and a never-used device are all refused.
    assert view.dispatch(request) and not hook.already_granted()
    device = TOTPDevice.objects.create(user=user, confirmed=False, last_t=42)
    assert view.dispatch(request) and not hook.already_granted()
    device.confirmed = True
    device.last_t = -1
    device.save()
    assert view.dispatch(request) and not hook.already_granted()
    device.last_t = 42
    device.save()
    # An existing device requires MFA on this login.
    profile["verified_at"] = time.time()
    assert view.dispatch(request) and not hook.already_granted()
    event.context.update(auth_method="auth_mfa", auth_method_args={"mfa_devices": [dict(
        app="authentik_stages_authenticator_totp", model_name="totpdevice", pk=device.pk)]})
    for invalid in ({"email_verified": False}, {"email": "other@example.invalid"}, {"id": "1"},
                    {"issuer": "https://other.invalid"}, {"oidc_sub": "other"}, {"verified_at": None},
                    {"verified_at": time.time() - 901}, {"verified_at": time.time() + 60}):
        with patch.dict(profile, **invalid):
            assert view.dispatch(request) and not hook.already_granted()
    with patch.dict(os.environ, INITIAL_ADMIN_TPU_UNTIL="0"):
        assert view.dispatch(request) and not hook.already_granted()
    for key in ("current", "old"):
        AuthenticatedSession.objects.create(user=user, session_id=key)
    duplicate = Link.objects.create(source=source, user=User.objects.create(attributes={}), identifier=TARGET)
    assert view.dispatch(request) and not hook.already_granted()
    duplicate.delete()
    User.objects.filter(pk=user.pk).update(attributes={"tpu_subject": TARGET})
    assert view.dispatch(request) and not hook.already_granted()
    User.objects.filter(pk=user.pk).update(attributes=user.attributes)
    with patch.object(type(user.groups), "add", side_effect=RuntimeError("test rollback")):
        try:
            view.dispatch(request)
        except RuntimeError as err:
            assert str(err) == "test rollback"
        else:
            raise AssertionError("grant not attempted")
    user.refresh_from_db()
    assert user.type == "external" and not hook.already_granted()
    assert not user.groups.exists()
    assert AuthenticatedSession.objects.count() == 2

    def login(_):
        try:
            return view.dispatch(request)
        finally:
            connections.close_all()

    with ThreadPoolExecutor(max_workers=8) as pool:
        assert all(pool.map(login, range(16)))
    user.refresh_from_db()
    assert user.type == "internal" and hook.already_granted()
    assert set(user.groups.values_list("name", flat=True)) == {"authentik Admins", team.name}

    assert list(AuthenticatedSession.objects.values_list("session_id", flat=True)) == ["current"]
    entries = yaml.safe_load((MODULES / "dev-access.yaml").read_text())["entries"]
    def expression(name):
        if name == "admin-otp":
            policy = ast.parse((MODULES / "panel_policy.py").read_text())
            rule = next(n for n in policy.body if isinstance(n, ast.Assign) and n.targets[0].id == "RULE")
            return ast.literal_eval(rule.value.func.value).strip()
        return next(e["attrs"]["expression"] for e in entries if e["identifiers"]["name"] == name)

    def evaluate(name):
        code = expression(name)
        scope = {}
        exec("def check(request):\n" + indent(code, "    "), scope)
        return scope["check"](Record(user=user, http_request=request))

    assert evaluate("tpu-dev-admission")
    assert evaluate("tpu-dev-profile") == {"preferred_username": TARGET, "groups": [team.name]}
    assert evaluate("admin-otp")
    with patch.dict(event.context, auth_method="password"):
        assert not evaluate("admin-otp")
    with patch.dict(event.context, auth_method_args={"mfa_devices": []}):
        assert not evaluate("admin-otp")
    assert evaluate("tpu-dev-email")["email_verified"]
    with patch.dict(event.context, source={}):
        assert not evaluate("tpu-dev-admission")
    with patch.dict(user.attributes, email_verified_address=""):
        assert not evaluate("tpu-dev-admission")
    user.groups.clear()
    connections.close_all()
    assert view.dispatch(request) and not user.groups.exists()
    assert not evaluate("tpu-dev-admission")
    stages.clear()
    user_settings._on_tpu_login(None, request, user)
    assert not stages and hook.already_granted()
    panel_membership(expression("tpu-dev-admission").strip(), expression("admin-otp"))
    print("Bootstrap: identity, deadline, OTP, rollback, concurrency, claims, session revocation OK")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(prefix="tpu-auth-") as root:
        # Never connect to a configured service or to a real Authentik database.
        for key in list(os.environ):
            if key.startswith("PG"):
                del os.environ[key]
        subprocess.run(["initdb", "-D", root, "-U", "bootstrap_test", "-A", "trust",
                        "--no-sync", "-E", "UTF8", "--locale=C"], check=True, stdout=subprocess.DEVNULL)
        ctl = ["pg_ctl", "-D", root, "-w"]
        subprocess.run(ctl + ["-l", root + "/postgres.log", "-o", f"-k '{root}' -h ''", "start"], check=True)
        try:
            exercise(root)
        finally:
            connections.close_all()
            subprocess.run(ctl + ["-m", "fast", "stop"], check=True)
