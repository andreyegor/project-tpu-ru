"""Entrypoint for a reviewed, root-owned release package on an existing VM."""
import os
import sys
from pathlib import Path

import common


def main(args):
    os.umask(0o077)
    site = common.text("target")
    common.require(site in ("dev", "prod") and args[:1] == [site], "Specify the packaged environment")
    common.require(os.geteuid() == 0, "Only the host administrator can run operations")
    package = Path(sys.argv[0]).absolute()
    common.secure(common.OPS, private=True)
    common.require(package.parent == common.OPS and
                   package.name == common.digest(common.secure(package, private=True).read_bytes()) + ".pyz",
                   "Check the installed operations package")
    common.controlled_host(site)
    if site == "prod":
        from production import entry
    else:
        from development import entry
    entry(args[1:])


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except Exception as error:
        common.note("STOP: " + common.event_error(error))
        sys.exit(1)
