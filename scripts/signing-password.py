#!/usr/bin/python3
"""Copy the SumiCar upload password from a headless credential or Secret Service to a private file."""
import os
from pathlib import Path
import stat
import sys


def from_file(path):
    # Open once, then validate the descriptor. Do not forward the password in argv or env.
    with os.fdopen(os.open(path, os.O_RDONLY | os.O_NONBLOCK | os.O_NOFOLLOW), "rb") as stream:
        info = os.fstat(stream.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_uid != os.geteuid() or info.st_mode & 0o077:
            sys.exit("Upload password must be a private file owned by the release user (0400 or 0600)")
        return stream.read()


def from_keyring(key, dbus):
    bus = dbus.SessionBus()

    def interface(path, kind):
        return dbus.Interface(bus.get_object("org.freedesktop.secrets", path),
                              "org.freedesktop.Secret." + kind)

    service = interface("/org/freedesktop/secrets", "Service")
    items, locked = service.SearchItems({"path": str(key), "xdg:schema": "dev.sumicar.Upload"})
    if not items:
        # Some Secret Service providers hide even the attributes of locked entries.
        default = service.ReadAlias("default")
        if locked or (default != "/" and dbus.Interface(
                bus.get_object("org.freedesktop.secrets", default),
                "org.freedesktop.DBus.Properties").Get("org.freedesktop.Secret.Collection", "Locked")):
            sys.exit("Signing keyring locked. Unlock it or set SUMICAR_UPLOAD_PASSWORD_FILE.")
        sys.exit("Missing dev.sumicar.Upload entry for the signing key")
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
    path = os.environ.get("SUMICAR_UPLOAD_PASSWORD_FILE")
    if path:
        try:
            password = from_file(path)
        except OSError as error:
            sys.exit("Cannot read SUMICAR_UPLOAD_PASSWORD_FILE: " + error.strerror)
    else:
        try:
            import dbus
        except ImportError:
            sys.exit("Install python3-dbus or set SUMICAR_UPLOAD_PASSWORD_FILE")
        try:
            password = from_keyring(key, dbus)
        except dbus.DBusException as error:
            sys.exit("Secret Service unavailable: " + error.get_dbus_name())
    if not password.strip():
        sys.exit("Empty signing password")
    with Path(sys.argv[2]).open("xb") as output:
        output.write(password)
