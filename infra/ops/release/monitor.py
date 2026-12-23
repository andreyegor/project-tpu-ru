"""Short-lived client authentication for the exact project HTTPS health requests."""
import os
import secrets
import tempfile
from pathlib import Path

from common import atomic, directory, ok, require, run, secure

ROOT = Path("/etc/project-dev-monitor")
PROBE = (ROOT / "probe.crt", ROOT / "probe.key")


def issue(root, name, days):
    with tempfile.TemporaryDirectory(dir=root) as folder:
        stage = Path(folder)
        run("openssl", "req", "-new", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1",
            "-nodes", "-subj", "/CN=project-dev-monitor", "-keyout", stage / "key", "-out", stage / "csr")
        atomic(stage / "ext", "basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature\n"
               "extendedKeyUsage=critical,clientAuth\nsubjectAltName=URI:urn:project:dev:monitor\n")
        run("openssl", "x509", "-req", "-in", stage / "csr", "-CA", root / "ca.crt", "-CAkey", root / "ca.key",
            "-set_serial", "0x" + secrets.token_hex(16), "-days", str(days), "-extfile", stage / "ext",
            "-out", stage / "cert")
        if days > 0:
            run("openssl", "verify", "-purpose", "sslclient", "-CAfile", root / "ca.crt", stage / "cert")
        atomic(root / (name + ".key"), (stage / "key").read_bytes())
        atomic(root / (name + ".crt"), (stage / "cert").read_bytes())


def prepare(root=ROOT):
    directory(root)
    if not (root / "ca.crt").exists():
        require(not (root / "ca.key").exists(), "Check monitor CA key before issuance")
        run("openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1",
            "-nodes", "-subj", "/CN=TPU dev monitor CA", "-days", "1825", "-keyout", root / "ca.key",
            "-out", root / "ca.crt", "-addext", "basicConstraints=critical,CA:TRUE,pathlen:0",
            "-addext", "keyUsage=critical,keyCertSign,cRLSign")
    secure(root / "ca.key", os.geteuid(), True)
    run("openssl", "x509", "-in", root / "ca.crt", "-noout", "-checkend", "7776000")
    cert = root / "probe.crt"
    if not cert.exists() or not ok("openssl", "x509", "-in", cert, "-noout", "-checkend", "172800"):
        issue(root, "probe", 7)
    for ext in ("key", "crt"):
        secure(root / ("probe." + ext), os.geteuid(), True)
    run("openssl", "verify", "-purpose", "sslclient", "-CAfile", root / "ca.crt", cert)
