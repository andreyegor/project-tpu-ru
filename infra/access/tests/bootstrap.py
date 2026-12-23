"""Contract test with Django models standing in for Authentik, on a private PostgreSQL socket."""
import os
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from textwrap import indent
from types import ModuleType, SimpleNamespace as Record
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

    class Link(Base):
        identifier = models.TextField()
        source = models.ForeignKey(Source, on_delete=models.CASCADE)
        user = models.ForeignKey(User, on_delete=models.CASCADE)

    with connection.schema_editor() as editor:
        for cls in (Group, User, Source, Link):
            editor.create_model(cls)
    stub("authentik.core.models", Group=Group, User=User,
         UserTypes=Record(INTERNAL="internal", EXTERNAL="external"))
    stub("authentik.core.sources.stage", PLAN_CONTEXT_SOURCES_CONNECTION="link")
    stub("authentik.events.signals", get_login_event=lambda request: request.event)
    stub("authentik.flows.stage", StageView=object)
    stub("authentik.flows.models", in_memory_stage=lambda view, **kwargs: Record(view=view, **kwargs))
    stub("authentik.flows.views.executor", SESSION_KEY_PLAN="plan")
    stub("authentik.sources.oauth.models", OAuthSource=Source, UserOAuthSourceConnection=Link)
    os.environ["INITIAL_ADMIN_TPU_USER_ID"] = TARGET
    sys.path.insert(0, str(MODULES))
    import tpu_bootstrap as hook
    import user_settings
    sys.modules["data.tpu_bootstrap"] = hook

    source = Source.objects.create()
    user = User.objects.create(attributes={"tpu_subject": TARGET, "email_verified_address": "test@example.invalid"})
    link = Link(source=source, identifier=TARGET)
    ctx = dict(is_sso=True, source=source, pending_user=user, link=link,
               oauth_userinfo={"data": {"user_id": int(TARGET)}})
    event = Record(action="login", user={"pk": user.pk},
                   context={"source": {"pk": source.pk.hex, "model_name": "oauthsource"}})
    stages = []
    plan = Record(context=ctx, append_stage=stages.append)
    request = Record(user=user, session={"plan": plan}, event=event)
    for invalid in ("", "0", "-1", "1.5", " 1", "01", "2147483648", "1"):
        with patch.dict(os.environ, INITIAL_ADMIN_TPU_USER_ID=invalid):
            assert not hook.matches(ctx, user, {})
    for info in (None, {}, {"sub": TARGET}, {"data": {"user_id": True}}, {"data": {"user_id": 1}}):
        assert not hook.matches(dict(ctx, oauth_userinfo=info), user, {})
    assert not hook.matches(ctx, user, {"authentik/impersonate/user": user})
    assert not hook.matches(dict(ctx, is_restored=True), user, {})
    assert not hook.matches(dict(ctx, source=Source(pk=source.pk, slug="other")), user, {})
    assert not hook.matches(dict(ctx, source=Source(pk=source.pk, user_matching_mode="email_link")), user, {})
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

    entries = yaml.safe_load((MODULES / "dev-access.yaml").read_text())["entries"]
    def evaluate(name):
        code = next(e["attrs"]["expression"] for e in entries if e["identifiers"]["name"] == name)
        scope = {}
        exec("def check(request):\n" + indent(code, "    "), scope)
        return scope["check"](Record(user=user, http_request=request))

    assert evaluate("tpu-dev-admission")
    assert evaluate("tpu-dev-profile") == {"groups": [team.name]}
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
    print("Bootstrap: identity, rollback, concurrency, claims, revocation OK")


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
