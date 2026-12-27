"""pgAdmin server settings. The gateway and Authentik both restrict access."""
import os

AUTHENTICATION_SOURCES = ["oauth2"]
OAUTH2_CONFIG = [{
    "OAUTH2_NAME": "authentik",
    "OAUTH2_DISPLAY_NAME": "ТПУ",
    "OAUTH2_CLIENT_ID": os.environ["PGADMIN_CLIENT_ID"],
    "OAUTH2_CLIENT_SECRET": os.environ["PGADMIN_CLIENT_SECRET"],
    "OAUTH2_SERVER_METADATA_URL": "https://devproject.red.tpu.ru/idp/application/o/tpu-dev-pgadmin/.well-known/openid-configuration",
    "OAUTH2_SCOPE": "openid email profile",
    "OAUTH2_USERNAME_CLAIM": "preferred_username",
}]
OAUTH2_AUTO_CREATE_USER = True
OAUTH2_AUTO_LOGIN = True
SESSION_COOKIE_NAME = "dev_pgadmin"
SESSION_COOKIE_PATH = "/database/"
SESSION_COOKIE_SECURE = True
SESSION_COOKIE_SAMESITE = "Lax"
ALLOW_SAVE_PASSWORD = False
UPGRADE_CHECK_ENABLED = False
