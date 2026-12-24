"""Exercise the actual workflow scripts with a temporary local Git remote."""
import os
import subprocess as sp
import tempfile
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
DIGEST = "sha256:" + "a" * 64

with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp) / "checkout"
    root.mkdir()
    env = dict(os.environ, GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1",
               GIT_ALLOW_PROTOCOL="file", GITHUB_STEP_SUMMARY=tmp + "/summary", RUNNER_TEMP=tmp,
               GITHUB_REF="refs/heads/dev", BACKEND=DIGEST, WEB=DIGEST, POSTGRES=DIGEST, PARENT="")

    def git(*args):
        return sp.check_output(["git", "-c", "user.name=CI", "-c", "user.email=ci@example.invalid", *args],
                               env=env, cwd=root, text=True, stderr=sp.PIPE).strip()

    def commit(file):
        path = root / file
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("a") as out:
            out.write("test change\n")
        git("add", ".")
        git("commit", "-qm", "test")
        git("push", "origin", "dev")
        env["GITHUB_SHA"] = git("rev-parse", "HEAD")

    def plan(hard=False):
        result = sp.check_output(["bash", SCRIPTS / "plan.sh"], cwd=root, text=True,
                                 env=dict(env, HARD=str(hard).lower()))
        return dict(line.split("=", 1) for line in result.splitlines())

    def publish(**values):
        return sp.run(["bash", SCRIPTS / "publish.sh"], cwd=root, env=dict(env, **values),
                      capture_output=True, text=True)

    git("init", "--bare", tmp + "/remote")
    git("init", "-qb", "dev")
    git("remote", "add", "origin", tmp + "/remote")
    commit("infra/dev/compose.yml")
    commit("infra/dev/pgadmin.py")
    commit("infra/dev/.env")
    initial = plan()
    assert initial["environment"] == "dev-infra"
    assert all(initial[key] == "build" for key in ("BACKEND", "WEB", "POSTGRES"))
    assert publish(WEB="missing").returncode and publish(GITHUB_REF="refs/heads/main").returncode
    assert publish().returncode == 0
    ref = "origin/release/dev"
    first = git("rev-parse", ref)
    assert git("ls-tree", "-r", "--name-only", ref).splitlines() == [
        "infra/dev/compose.yml", "infra/dev/pgadmin.py", "infra/dev/release.env"]
    assert git("rev-list", "--count", ref) == "1"
    assert plan()["release"] == "false" and plan(True)["WEB"] == "build"
    commit("docs/deploy.md")
    assert plan()["release"] == "false"
    commit("infra/dev/compose.yml")
    config = plan()
    assert config["environment"] == "dev-infra" and config["release"] == "true"
    assert all(config[key] == DIGEST for key in ("BACKEND", "WEB", "POSTGRES"))
    env["PARENT"] = first
    assert publish().returncode == 0
    first = git("rev-parse", ref)
    commit("apps/frontend-main/src/test.ts")
    current = plan()
    assert current["WEB"] == "build" and current["BACKEND"] == current["POSTGRES"] == DIGEST
    assert current["parent"] == first and current["environment"] == "dev-release"
    env["PARENT"] = first
    assert publish().returncode == 0
    assert publish(WEB="sha256:" + "b" * 64).returncode  # non-fast-forward
    assert git("rev-parse", ref + "^") == first
    commit("apps/backend/src/main/test.scala")
    assert plan()["BACKEND"] == "build" and plan()["WEB"] == DIGEST
    old = env["GITHUB_SHA"]
    commit("infra/dev/init-db.sh")
    assert plan()["POSTGRES"] == "build" and plan()["environment"] == "dev-infra"
    git("checkout", "--detach", old)
    assert "Superseded" in publish(GITHUB_SHA=old).stdout
print("Release planning, digest validation, allowlist, stale and competing releases passed")
