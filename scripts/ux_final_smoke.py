#!/usr/bin/env python3
"""Read-only UI acceptance on the freshly installed disposable RC emulator.
No data entry, save, backend or external account actions. Capture XML/screenshots
for diagnosis; fails closed when an expected screen is not reached.
"""
import argparse
import json
import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "it.edilmilan.ge360"
OUT = pathlib.Path("rc-diagnostics")
ROUTES = (
    ("Cantieri", "cantieri.JobsitesActivity", "+ Nuovo cantiere", "Nuovo cantiere", "0 cantieri · Tutti"),
    ("Preventivi", "preventivi.EstimatesActivity", "+ Nuovo preventivo", "Nuovo preventivo", "0 di 0 preventivi"),
    ("Rilievi", "planimetrie.FloorPlansActivity", "+ Nuovo rilievo", "Nuovo rilievo", "0 di 0 rilievi"),
)
REMOTE = "/sdcard/ge360-ux-audit.xml"
BOUNDS = re.compile(r"^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$")


def center(bounds):
    match = BOUNDS.fullmatch(bounds)
    if not match:
        raise ValueError("Invalid bounds")
    x1, y1, x2, y2 = map(int, match.groups())
    if x2 <= x1 or y2 <= y1:
        raise ValueError("Empty bounds")
    return (x1 + x2) // 2, (y1 + y2) // 2


def find_node(root, label, attribute="text", clickable=False):
    matches = [node for node in root.iter("node")
               if node.get(attribute, "").casefold() == label.casefold()
               and node.get("enabled") == "true"
               and (not clickable or node.get("clickable") == "true")]
    if len(matches) != 1:
        raise ValueError(f"Expected one enabled {attribute}={label!r}, found {len(matches)}")
    return matches[0]


class Audit:
    def __init__(self, serial):
        self.serial = serial
        self.results = []

    def adb(self, *args, timeout=30, binary=False):
        result = subprocess.run(["adb", "-s", self.serial, *args],
                                check=True, stdout=subprocess.PIPE,
                                stderr=subprocess.PIPE, timeout=timeout)
        return result.stdout if binary else result.stdout.decode("utf-8", "replace")

    def snapshot(self):
        self.adb("shell", "uiautomator", "dump", REMOTE, timeout=30)
        raw = self.adb("shell", "cat", REMOTE)
        return ET.fromstring(raw)

    def capture(self, name):
        root = self.snapshot()
        ET.ElementTree(root).write(OUT / f"ux-{name}.xml", encoding="utf-8")
        (OUT / f"ux-{name}.png").write_bytes(self.adb("exec-out", "screencap", "-p", binary=True))
        return root

    def wait_node(self, label, attribute="text", clickable=False):
        last = None
        for _ in range(5):
            try:
                return find_node(self.snapshot(), label, attribute, clickable)
            except (ValueError, ET.ParseError, subprocess.SubprocessError) as exc:
                last = exc
                time.sleep(1)
        raise RuntimeError(f"Missing UI element: {label}: {last}")

    def tap(self, label, attribute="text", clickable=False):
        x, y = center(self.wait_node(label, attribute, clickable).get("bounds", ""))
        self.adb("shell", "input", "tap", str(x), str(y))

    def expect_activity(self, suffix):
        expected = PACKAGE + "." + suffix
        for _ in range(10):
            state = self.adb("shell", "dumpsys", "activity", "activities")
            lines = [line for line in state.splitlines()
                     if "mResumedActivity:" in line or "topResumedActivity=" in line]
            if any(expected in line or (PACKAGE + "/." + suffix) in line for line in lines):
                return
            time.sleep(1)
        raise RuntimeError(f"Activity not resumed: {expected}")

    def home(self):
        self.expect_activity("MainActivity")
        self.wait_node("Oggi", "content-desc", True)

    def back(self):
        self.adb("shell", "input", "keyevent", "KEYCODE_BACK")

    def restart(self):
        self.adb("shell", "am", "force-stop", PACKAGE)
        result = self.adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
        if not re.search(r"^Status: ok\s*$", result, re.M):
            raise RuntimeError("Restart failed")
        self.home()

    def route(self, tab, activity, button, dialog, count):
        self.home()
        self.tap(tab, "content-desc", True)
        self.expect_activity(activity)
        self.wait_node(button)
        # Fresh install must contain no business records, including after cancel.
        self.wait_node(count)
        self.capture("archive-" + tab.lower())
        self.back()
        self.home()
        self.tap("Aggiungi rapidamente", "content-desc", True)
        self.wait_node("Cosa vuoi aggiungere?")
        self.tap(dialog)
        self.expect_activity(activity)
        self.wait_node(dialog)
        self.wait_node("Annulla")
        self.capture("create-" + tab.lower())
        self.tap("Annulla")
        self.wait_node(button)
        self.wait_node(count)
        self.back()
        self.home()
        self.results.append({"case": "direct_and_cancel_" + tab.lower(), "status": "PASS"})

    def run(self):
        self.home()
        self.capture("home-light")
        for route in ROUTES:
            self.route(*route)
        self.adb("shell", "cmd", "uimode", "night", "yes")
        self.adb("shell", "settings", "put", "system", "font_scale", "1.5")
        self.restart()
        self.capture("home-night-large")
        self.tap("Preventivi", "content-desc", True)
        self.expect_activity("preventivi.EstimatesActivity")
        self.wait_node("+ Nuovo preventivo")
        self.capture("estimates-night-large")
        self.back()
        self.home()
        self.results.append({"case": "night_large_text_navigation", "status": "PASS"})
        crash = self.adb("logcat", "-b", "crash", "-d")
        (OUT / "ux-crash-log.txt").write_text(crash, encoding="utf-8")
        if "Process: " + PACKAGE + "," in crash:
            raise RuntimeError("App crash during UX smoke")
        self.results.append({"case": "no_matching_crash", "status": "PASS"})


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    args = parser.parse_args()
    # Refuse real phones or ambiguous targets; outer RC script also refuses an existing installation.
    listing = subprocess.check_output(["adb", "devices"], text=True).splitlines()[1:]
    online = [line.split() for line in listing if line.strip()]
    if online != [[args.serial, "device"]] or not re.fullmatch(r"emulator-\d+", args.serial):
        raise SystemExit("Exactly one disposable emulator required")
    OUT.mkdir(exist_ok=True)
    audit = Audit(args.serial)
    old_font = audit.adb("shell", "settings", "get", "system", "font_scale").strip()
    try:
        # The RC job owns this emulator. No customer accounts or data are present.
        audit.adb("shell", "cmd", "uimode", "night", "no")
        audit.adb("shell", "settings", "put", "system", "font_scale", "1.0")
        audit.restart()
        audit.run()
    except Exception as exc:
        audit.results.append({"case": "failure", "status": "FAIL", "reason": str(exc)})
        try:
            audit.capture("failure")
        except Exception:
            pass
        raise
    finally:
        (OUT / "ux-summary.json").write_text(json.dumps(audit.results, indent=2), encoding="utf-8")
        audit.adb("shell", "cmd", "uimode", "night", "no")
        if old_font == "null":
            audit.adb("shell", "settings", "delete", "system", "font_scale")
        else:
            audit.adb("shell", "settings", "put", "system", "font_scale", old_font)
        audit.adb("shell", "rm", "-f", REMOTE)


if __name__ == "__main__":
    main()
