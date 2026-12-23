"""Pin both public identities before starting the diagnostic agent. Never use a registration key."""
import re

import common as c

SERVER = "dev-terminal"
SETTINGS = dict(address="", enabled=True, insecure_tls=False, auto_rotate_keys=False,
                auto_prune=False, stats_monitoring=False, send_unreachable_alerts=False,
                send_cpu_alerts=False, send_mem_alerts=False, send_disk_alerts=False)
COMMAND = "/usr/bin/bash --noprofile --norc -i"


def public(value):
    c.require(isinstance(value, str) and re.fullmatch(r"[A-Za-z0-9+/]{59}=\.[A-Za-z0-9+/]{43}=", value),
              "Expected pinned Komodo 2.4 key and fingerprint")
    return value


def core_key(core):
    return public(core.call("read/GetCoreInfo")["public_key"])


def matches(server, pub):
    info = server["info"]
    c.require(server["name"] == SERVER and info["public_key"] + "." + info["public_key_post_quantum"] == public(pub)
              and not any(info[k] for k in ("attempted_public_key", "pending_public_key",
                                            "pending_public_key_post_quantum"))
              and all(server["config"].get(k) == v for k, v in SETTINGS.items()),
              "Review native diagnostic agent identity or configuration")
