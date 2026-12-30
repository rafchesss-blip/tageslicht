#!/usr/bin/env python3
"""Spielt Tageslicht.apk per WLAN auf das bereits gekoppelte Handy.

Auf dem Handy muss nur "Debugging über WLAN" eingeschaltet sein. Android vergibt
dafür jedes Mal einen neuen Port, den dieses Skript auf dem Handy selbst sucht.
Aufruf: python3 aufspielen.py [--debugging] [IP-Adresse des Handys]
--debugging erlaubt der App, "Debugging über WLAN" zu Hause selbst wieder einzuschalten.
Ohne Angabe gilt die Adresse aus der Datei handy.txt.
"""
import asyncio
import pathlib
import subprocess
import sys

HERE = pathlib.Path(__file__).resolve().parent
APK = HERE / "Tageslicht.apk"
ARGS = [a for a in sys.argv[1:] if a != "--debugging"]
if ARGS:
    IP = ARGS[0]
elif (HERE / "handy.txt").exists():
    IP = (HERE / "handy.txt").read_text().strip()
else:
    sys.exit("Bitte die IP-Adresse des Handys angeben: python3 aufspielen.py 192.168.x.y")


def adb(*args, timeout=30):
    try:
        r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
        return (r.stdout + r.stderr).strip()
    except subprocess.TimeoutExpired:
        return "Zeit abgelaufen"


async def open_ports():
    limit = asyncio.Semaphore(400)
    found = []

    async def probe(port):
        async with limit:
            try:
                _, w = await asyncio.wait_for(asyncio.open_connection(IP, port), 1.5)
                found.append(port)
                w.close()
            except (OSError, asyncio.TimeoutError):
                pass

    await asyncio.gather(*(probe(p) for p in range(30000, 61000)))
    return sorted(found)


def main():
    ports = asyncio.run(open_ports())
    print("Offene Ports:", ports or "keine")
    for port in ports:
        device = f"{IP}:{port}"
        if "connected to" not in adb("connect", device) or adb("-s", device, "get-state") != "device":
            adb("disconnect", device)
            continue
        print("Verbunden:", device, adb("-s", device, "shell", "getprop", "ro.product.model"))
        result = adb("-s", device, "install", "-r", str(APK), timeout=300)
        print(result)
        if "--debugging" in sys.argv:
            print("Erlaubnis:", adb("-s", device, "shell", "pm grant de.tageslicht.launcher android.permission.WRITE_SECURE_SETTINGS") or "erteilt")
            # Der Wächter prüft die Erlaubnis beim Start, darum startet die App hiermit neu.
            adb("-s", device, "install", "-r", str(APK), timeout=300)
        # Fertig übersetzt läuft die App vom ersten Start an flüssig.
        print("Übersetzt:", adb("-s", device, "shell", "cmd package compile -m speed -f de.tageslicht.launcher", timeout=240))
        print(adb("-s", device, "shell", "dumpsys package de.tageslicht.launcher | grep versionName"))
        return 0 if "Success" in result else 1
    print("Handy nicht gefunden. Ist 'Debugging über WLAN' an und das Handy im selben WLAN?")
    return 1


sys.exit(main())
