"""Contract checks without a running Docker daemon, Core or application."""
import json
import os
import subprocess
import tempfile
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
DEV = "dev-backend"


def run(*cmd, **kwargs):
    return subprocess.check_output(cmd, text=True, **kwargs).strip()


def compose(folder, *flags):
    source = ROOT / "infra" / folder
    values = {"DEV_SHA": "a" * 40, "PATH": os.environ["PATH"], "HOME": os.environ["HOME"]}
    for line in (source / ".env.example").read_text().splitlines():
        if line and not line.startswith("#"):
            key, value = line.split("=", 1)
            values[key] = value or "test-value"
    return json.loads(run("docker", "compose", "--env-file", "/dev/null", "-f", source / "compose.yml",
                          "config", "--format", "json", *flags, env=values))


dev, core, access = map(compose, ["dev", "deploy", "access"])
assert [dev["name"], core["name"], access["name"]] == [DEV, "komodo", "access"]
for project in (dev, core, access):
    for service in project["services"].values():
        assert all(p["host_ip"] == "127.0.0.1" for p in service.get("ports", []))
        assert not service.get("privileged")
services = dev["services"]
assert set(services) == {"backend", "web", "postgres", "pgadmin", "meilisearch", "scalar",
                         "sentence-transformer", "dozzle"}
for key in ("backend", "web"):
    svc = services[key]
    assert "build" in svc and "image" not in svc and "healthcheck" in svc
    assert svc["labels"]["org.opencontainers.image.revision"] == "a" * 40
assert set(services["web"]["build"]["args"]) == {"TPU_OAUTH_CLIENT_ID"}
assert services["dozzle"]["environment"]["DOZZLE_AUTH_PROVIDER"] == "forward-proxy"
assert all("logs" not in svc["networks"] for key, svc in services.items() if key != "dozzle")
assert core["services"]["core"]["environment"]["KOMODO_HOST"] == "https://devproject.red.tpu.ru/deploy"

resources = tomllib.loads((ROOT / "infra/deploy/dev.toml").read_text())
stack, = resources["stack"]
procedure, = resources["procedure"]
action, = resources["action"]
cfg = stack["config"]
assert not any(item["config"]["webhook_enabled"] for item in (action, stack, procedure))
assert stack["name"] == cfg["project_name"] == DEV and cfg["branch"] == "dev"
assert cfg["run_directory"] == "infra/dev" and cfg["file_paths"] == ["compose.yml"]
assert cfg["run_build"] and not cfg["auto_update"] and not cfg["destroy_before_deploy"]
assert all(not f["track"] for f in cfg["additional_env_files"])
assert cfg["skip_secret_interp"]
assert cfg["compose_cmd_wrapper_include"] == ["config"]
assert cfg["compose_cmd_wrapper"] == "[[COMPOSE_COMMAND]] --no-interpolate"
recorded = compose("dev", "--no-interpolate")
assert set(recorded["services"]) == set(services) and "test-value" not in json.dumps(recorded)
assert all("env_file" not in service for service in services.values())
assert not procedure["config"]["schedule_enabled"] and not action["config"]["schedule_enabled"]
assert procedure["config"]["stage"][0]["executions"][0]["execution"]["params"]["action"] == action["name"]
subprocess.run(["node", ROOT / "infra/deploy/tests/action.mjs"], input=action["config"]["file_contents"],
               text=True, check=True)
for command in (cfg["pre_deploy"]["command"], cfg["post_deploy"]["command"]):
    run("sh", "-n", "-c", command)
run("sh", "-n", ROOT / "infra/access/systemd/watch.sh")

# Exercise the exact Pre Deploy gate in a clean clone and with unreviewed content.
with tempfile.TemporaryDirectory() as work:
    root = Path(work)
    folder = root / "infra/dev"
    folder.mkdir(parents=True)
    file = folder / "compose.yml"
    file.write_text("services: {}\n")
    def git(*args):
        return run("git", "-c", "core.hooksPath=/dev/null", "-C", root, *args)
    git("init", "-q")
    git("add", "infra")
    git("-c", "user.name=Test", "-c", "user.email=test@example.invalid", "commit", "-qm", "test")
    receipt = root / "revision"
    approval = root / "approved"
    gate = cfg["pre_deploy"]["command"].replace("/opt/project-dev/approved-trees", '"$APPROVED"')
    gate = gate.replace("/var/lib/komodo-periphery/dev-revision.env", '"$RECEIPT"')
    def prepare():
        return subprocess.run(["sh", "-ec", gate], cwd=folder, capture_output=True,
                              env=dict(os.environ, APPROVED=str(approval), RECEIPT=str(receipt))).returncode
    approval.touch()
    assert prepare() != 0 and not receipt.exists()
    approval.write_text(git("rev-parse", "HEAD:infra/dev") + "\n")
    assert prepare() == 0 and receipt.read_text().strip() == "DEV_SHA=" + git("rev-parse", "HEAD")
    file.write_text("services: {unapproved: {}}\n")
    assert prepare() != 0
print("Compose, Komodo resources and Git approval checks passed")
