"""Verify the approved Periphery executable on the host."""
import hashlib

SHA256 = "ff36cbf8310cdb2497c57189eaa445b3830a0a82580881c41d74b037a4baf369"
SIZE = 27465744


def verify(data):
    if len(data) != SIZE or hashlib.sha256(data).hexdigest() != SHA256:
        raise RuntimeError("Unexpected Periphery 2.4.0 binary")
