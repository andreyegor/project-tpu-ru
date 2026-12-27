"""Dev gateway entitlements. Only the explicit initial setup writes group bindings."""

GATEWAY = "tpu-dev-access"
BASIC = {"app.access", "admin.access", "api.access", "docs.access"}
PANELS = {"logs.read", "database.access", "deploy.read", "deploy.execute",
          "terminal.access", "idp.manage"}
# The two grants may come from different groups. Eligibility alone opens no route.
KNOWN = BASIC | PANELS | {"terminal.eligible"}


def rights(user):
    from django.db.models import Q
    from django.utils.timezone import now
    from authentik.core.models import ApplicationEntitlement

    if not user.pk or not user.is_active:
        return set()
    # Restrict native entitlements to positive, current group bindings. Never
    # consume a personal assignment, negated group or a grant from another app.
    names = set(ApplicationEntitlement.objects.filter(
        Q(bindings__expires__isnull=True) | Q(bindings__expires__gt=now()),
        app__slug=GATEWAY, name__in=KNOWN, bindings__group__in=user.all_groups(),
        bindings__enabled=True, bindings__negate=False, bindings__dry_run=False,
    ).values_list("name", flat=True))
    if "terminal.eligible" not in names:
        names.discard("terminal.access")
    names.discard("terminal.eligible")
    if "deploy.read" not in names:
        names.discard("deploy.execute")
    return names


def needs_panel_otp(user):
    return bool(rights(user) & PANELS)


def initialize():
    """An explicit one-time seed, never called during startup or blueprint sync."""
    from django.db import transaction
    from authentik.core.models import Application, ApplicationEntitlement, Group
    from authentik.policies.models import PolicyBinding

    with transaction.atomic():
        app = Application.objects.select_for_update().get(slug=GATEWAY, policy_engine_mode="all")
        if ApplicationEntitlement.objects.filter(app=app, name__in=KNOWN).exists():
            raise ValueError("Entitlements already exist. Review assignments in Authentik.")
        initial = {
            "testers": BASIC,
            "analysts": BASIC,
            "developers": BASIC | {"logs.read", "database.access", "deploy.read"},
            "admins": BASIC | (PANELS - {"terminal.access"}) | {"terminal.eligible"},
            "terminal": {"terminal.access"},
        }
        groups = {role: Group.objects.get(name="tpu-dev-" + role, is_superuser=False)
                  for role in initial}
        for name in sorted(KNOWN):
            target = ApplicationEntitlement.objects.create(app=app, name=name)
            for order, (role, grants) in enumerate(initial.items()):
                if name in grants:
                    PolicyBinding.objects.create(target=target, group=groups[role], order=order,
                                                 enabled=True, negate=False, dry_run=False, failure_result=False)
