"""Inspect every Docker layer separately, including files deleted in later layers."""
import io
import json
import re
import subprocess
import sys
import tarfile
import tempfile
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
SENSITIVE = re.compile(
    r"(^|/)(\.env(?:\..*)?|\.git|\.ssh|\.aws|\.npmrc|\.netrc|id_rsa|id_ed25519|"
    r"\.docker/config\.json|run/secrets|app/uploads|var/lib/postgresql/18/docker)(/|$)"
    r"|\.(key|p12|pfx|dump|bak|sqlite3?|kdbx|sql\.gz)$", re.I)


# Additional tripwires for project files, including browser bundles and migrations.
PRIVATE_DATA = re.compile(
    rb"\b[\w.%+-]+@(?:[\w.-]+\.)*tpu\.ru\b|\+7[ (.-]*\d{3}[ ).-]*\d{3}[ .-]*\d{2}[ .-]*\d{2}"
    rb"|(?<![\d.])(?:10\.\d{1,3}|192\.168|172\.(?:1[6-9]|2\d|3[01]))\.\d{1,3}\.\d{1,3}(?![.\d])", re.I)


def scan(archive, reference, standard_layers, directory):
    manifest, = json.load(archive.extractfile("manifest.json"))
    config = archive.extractfile(manifest["Config"]).read()
    (directory / "config.json").write_bytes(config)
    layers = json.loads(config)["rootfs"]["diff_ids"]
    if not layers:
        raise ValueError("Empty image")

    def record(name, data):
        nonlocal count
        if SENSITIVE.search(name) or (name.startswith(("srv/", "app/dev-ui/")) and name.endswith(".map")):
            raise ValueError("Unexpected data, credentials or source maps in the image")
        if name.startswith(("ru/tpu/", "db/", "srv/", "docker-entrypoint-initdb.d/")):
            if PRIVATE_DATA.search(data.replace(b"support@tpu.ru", b"")):
                raise ValueError("Check possible contact or internal address in project files")
        # Never materialize archive paths, links or device nodes on the runner.
        count += 1
        (directory / f"{count}.txt").write_bytes(data)

    count = 0
    for digest, blob in zip(layers, manifest["Layers"], strict=True):
        with tarfile.open(fileobj=archive.extractfile(blob), mode="r|*") as layer:
            for item in layer:
                if not item.isfile():
                    continue
                name = item.name.removeprefix("./")
                # Only Debian's public test key in a verified upstream postgres:18 layer.
                if name == "etc/ssl/private/ssl-cert-snakeoil.key" and digest in standard_layers:
                    print("Stock PostgreSQL TLS fixture in", digest)
                    continue
                data = layer.extractfile(item).read()
                if name == "app/app.jar":
                    with zipfile.ZipFile(io.BytesIO(data)) as jar:
                        for member in jar.infolist():
                            if member.is_dir():
                                continue
                            value = jar.read(member)
                            if member.filename.endswith(".class"):
                                if not member.filename.startswith("ru/tpu/"):
                                    continue
                                value = b"\n".join(re.findall(rb"[ -~]{6,}", value))
                            record(member.filename, value)
                else:
                    record(name, data)
    print(f"Inspected {len(layers)} layers and {count} files in {reference}", flush=True)
    subprocess.run(["gitleaks", "dir", str(directory), "--config", str(HERE / "gitleaks.toml"),
                    "--ignore-gitleaks-allow", "--redact=100", "--no-banner"], check=True)


if __name__ == "__main__":
    image, component = sys.argv[1:]
    upstream = []
    if component == "postgres":
        subprocess.run(["docker", "pull", "--quiet", "postgres:18"], check=True)
        upstream = json.loads(subprocess.check_output(
            ["docker", "image", "inspect", "--format", "{{json .RootFS.Layers}}", "postgres:18"]))
    with tempfile.TemporaryDirectory() as work:
        path = Path(work) / "image.tar"
        subprocess.run(["docker", "image", "save", "--platform=linux/amd64", "-o", path, image], check=True)
        destination = Path(work) / "scan"
        destination.mkdir()
        with tarfile.open(path) as archive:
            scan(archive, image, upstream, destination)
