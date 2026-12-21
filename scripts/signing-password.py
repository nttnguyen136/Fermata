#!/usr/bin/python3
"""Copy the SumiCar upload password from Linux Secret Service to a private file."""
import os
from pathlib import Path
import sys

import dbus


def read_password(key):
    bus = dbus.SessionBus()

    def interface(path, kind):
        return dbus.Interface(bus.get_object("org.freedesktop.secrets", path),
                              "org.freedesktop.Secret." + kind)

    service = interface("/org/freedesktop/secrets", "Service")
    items, _ = service.SearchItems({"path": str(key), "xdg:schema": "dev.sumicar.Upload"})
    if len(items) != 1:
        sys.exit("Expected one unlocked dev.sumicar.Upload entry for the signing key")
    _, session = service.OpenSession("plain", dbus.String("", variant_level=1))
    try:
        return bytes(interface(items[0], "Item").GetSecret(session)[2])
    finally:
        interface(session, "Session").Close()


if __name__ == "__main__":
    os.umask(0o077)
    key = Path(sys.argv[1])
    try:
        password = read_password(key)
    except dbus.DBusException as error:
        sys.exit("Secret Service unavailable: " + error.get_dbus_name())
    if not password:
        sys.exit("Empty password in Secret Service")
    with Path(sys.argv[2]).open("xb") as output:
        output.write(password)
