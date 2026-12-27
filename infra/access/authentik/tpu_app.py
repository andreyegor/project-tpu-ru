"""Loaded by data.user_settings, after the Authentik applications are installed."""
from django.apps import AppConfig


class TPUConfig(AppConfig):
    name = "data"
    label = "tpu_project"
    path = "/data"

    def ready(self):
        from data import tpu_source  # noqa: F401
