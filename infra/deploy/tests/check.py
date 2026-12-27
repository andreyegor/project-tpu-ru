"""Contract checks without a running Docker daemon, Core or application."""
import json
import os
import re
import subprocess
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
DIGEST = "sha256:" + "a" * 64


def compose(folder, *flags):
    source = ROOT / "infra" / folder
    values = {"PATH": os.environ["PATH"], "HOME": os.environ["HOME"]}
    for line in (source / ".env.example").read_text().splitlines():
        if line and not line.startswith("#"):
            key, value = line.split("=", 1)
            values[key] = value or "test-value"
    if folder == "dev":
        values["DOCKER_SOCKET_GID"] = "1234"
    for image in ("BACKEND", "WEB", "POSTGRES", "KOMODO_CORE"):
        values[image + "_DIGEST"] = DIGEST
    return json.loads(subprocess.check_output(
        ["docker", "compose", "--env-file", "/dev/null", "-f", source / "compose.yml",
         "config", "--format", "json", *flags], env=values))


dev, core, access = map(compose, ["dev", "deploy", "access"])
assert [dev["name"], core["name"], access["name"]] == ["dev-backend", "komodo", "access"]
for project in (dev, core, access):
    for service in project["services"].values():
        assert all(p["host_ip"] == "127.0.0.1" for p in service.get("ports", []))
        assert not service.get("privileged") and "build" not in service
        assert service["logging"]["driver"] == "local"
        assert set(service["logging"]["options"]) >= {"max-size", "max-file"}

services = dev["services"]
assert set(services) == {"backend", "web", "postgres", "pgadmin", "meilisearch", "scalar",
                         "sentence-transformer", "dozzle", "socket-proxy"}
for key in ("backend", "web", "postgres"):
    assert services[key]["image"] == f"ghcr.io/andreyegor/project-tpu-ru/dev-{key}@{DIGEST}"
    assert "healthcheck" in services[key]
for key in ("postgres", "meilisearch", "sentence-transformer"):
    assert services["backend"]["depends_on"][key]["condition"] == "service_healthy"
    assert services[key]["healthcheck"]["test"]

proxy = services["socket-proxy"]
assert proxy["group_add"] == ["1234"]
assert {name for name, svc in services.items() if svc.get("group_add")} == {"socket-proxy"}
assert dev["networks"]["logs"]["internal"] and not proxy.get("ports")
assert {name for name, svc in services.items() if "logs" in svc["networks"]} == {"dozzle", "socket-proxy"}
assert [name for name, svc in services.items() if any(
    v.get("source") == "/var/run/docker.sock" for v in svc.get("volumes", []))] == ["socket-proxy"]
assert set(k for k in proxy["environment"] if k.startswith("SP_ALLOW_")) == {"SP_ALLOW_GET", "SP_ALLOW_HEAD"}
allowed = re.compile(proxy["environment"]["SP_ALLOW_GET"]).fullmatch
assert allowed("/v1.47/containers/abc123abc123/logs") and allowed("/events")
assert not allowed("/v1.47/containers/abc123abc123/json") and not allowed("/containers/abc123abc123/archive")
assert services["dozzle"]["environment"]["DOZZLE_REMOTE_HOST"] == "tcp://socket-proxy:2375"
assert services["dozzle"]["environment"]["DOZZLE_AUTH_PROVIDER"] == "forward-proxy"
assert [arg for arg in access["services"]["gateway"]["command"] if arg.startswith("--allowed-group")] == [
    "--allowed-group=dev.entry"]
for name in ("server", "worker"):
    assert any(c["target"] == "/data/entitlements.py" for c in access["services"][name]["configs"])
assert core["services"]["core"]["environment"]["KOMODO_OIDC_ALLOWED_GROUPS"] == "deploy.read"
assert core["services"]["core"]["image"].endswith("dev-komodo@" + DIGEST)
assert core["services"]["core"]["environment"]["KOMODO_HOST"] == "https://devproject.red.tpu.ru/deploy"

resources = tomllib.loads((ROOT / "infra/deploy/dev.toml").read_text())
stack, = resources["stack"]
procedure, = resources["procedure"]
cfg = stack["config"]
assert "action" not in resources and "pre_deploy" not in cfg and "post_deploy" not in cfg
assert not any(item["config"]["webhook_enabled"] for item in (stack, procedure))
assert stack["name"] == cfg["project_name"] == dev["name"] and cfg["branch"] == "release/dev"
assert cfg["run_directory"] == "infra/dev" and cfg["file_paths"] == ["compose.yml"]
assert cfg["registry_provider"] == cfg["registry_account"] == ""
assert not cfg["run_build"] and cfg["auto_pull"] and not cfg["auto_update"] and not cfg["destroy_before_deploy"]
assert cfg["additional_env_files"] == [{"path": "/opt/project-dev/.env", "track": False},
                                       {"path": "release.env", "track": True}]
assert cfg["config_files"][0]["path"] == "pgadmin.py"
assert cfg["skip_secret_interp"] and cfg["compose_cmd_wrapper_include"] == ["config"]
assert cfg["compose_cmd_wrapper"] == "[[COMPOSE_COMMAND]] --no-interpolate"
assert "test-value" not in json.dumps(compose("dev", "--no-interpolate"))
assert not procedure["config"]["schedule_enabled"]
assert procedure["config"]["stage"][0]["executions"][0]["execution"] == {
    "type": "DeployStackIfChanged", "params": {"stack": dev["name"]}}
subprocess.run(["sh", "-n", ROOT / "infra/access/systemd/watch.sh"], check=True)
print("Compose, log limits, proxy permissions and native Komodo release checks passed")
