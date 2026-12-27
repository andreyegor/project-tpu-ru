"""Optional hook for the pinned Authentik server. Do not import models at startup."""
import os

from django.contrib.auth.signals import user_logged_in


def _on_tpu_login(sender, request, user, **kwargs):
    if request is None:
        return

    from authentik.flows.models import in_memory_stage
    from authentik.flows.views.executor import SESSION_KEY_PLAN
    from data.tpu_bootstrap import BootstrapStage, already_granted, matches

    plan = request.session.get(SESSION_KEY_PLAN)
    if plan and matches(plan.context, user, request.session) and not already_granted():
        # The source connection is saved AFTER the login signal during enrollment.
        # Run after Authentik's PostSourceStage and subsequent group updates.
        plan.append_stage(in_memory_stage(
            BootstrapStage, login_user_id=user.pk, login_source_id=plan.context["source"].pk
        ))


if os.environ.get("INITIAL_ADMIN_TPU_USER_ID"):
    user_logged_in.connect(_on_tpu_login, dispatch_uid="tpu.initial_admin", weak=False)

INSTALLED_APPS = ["data.tpu_app.TPUConfig"]
