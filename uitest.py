#!/usr/bin/env python3
"""Tiny adb UI driver: dump, tap by text, type. No deps."""
import os, re, subprocess, sys, tempfile, time, xml.etree.ElementTree as ET

ADB_BIN = os.environ.get("ADB", os.path.expanduser("~/.local/platform-tools/adb"))
UI_XML = os.path.join(tempfile.gettempdir(), "ui.xml")

def _serial():
    out = subprocess.run([ADB_BIN, "devices"], capture_output=True, text=True).stdout
    for line in out.splitlines()[1:]:
        if line.strip().endswith("device"):
            return line.split()[0]
    raise SystemExit("no adb device")

ADB = [ADB_BIN, "-s", _serial()]

def sh(*a, **kw):
    return subprocess.run(ADB + list(a), capture_output=True, text=True, timeout=120, **kw)

def dump():
    sh("shell", "uiautomator dump /sdcard/ui.xml")
    sh("pull", "/sdcard/ui.xml", UI_XML)
    return ET.parse(UI_XML).getroot()

def nodes(root=None):
    root = root or dump()
    out = []
    for n in root.iter("node"):
        b = n.get("bounds") or ""
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", b)
        if not m: continue
        x1, y1, x2, y2 = map(int, m.groups())
        out.append(dict(text=n.get("text") or "", desc=n.get("content-desc") or "",
                        cls=n.get("class") or "", clickable=n.get("clickable") == "true",
                        bounds=(x1, y1, x2, y2), center=((x1 + x2) // 2, (y1 + y2) // 2)))
    return out

def find(text, root=None, nth=0, cls=None):
    hits = [n for n in nodes(root) if text in n["text"] and (cls is None or cls in n["cls"])]
    return hits[nth] if len(hits) > nth else None

def tap(x, y):
    sh("shell", "input", "tap", str(x), str(y))

def tap_text(text, nth=0, cls=None):
    n = find(text, nth=nth, cls=cls)
    if not n:
        print(f"NOT FOUND: {text!r}")
        return False
    tap(*n["center"]); time.sleep(0.8)
    return True

def typ(s):
    sh("shell", "input", "text", s.replace(" ", "%s"))
    time.sleep(0.5)

def hide_kb():
    sh("shell", "input", "keyevent", "111")  # ESCAPE closes IME
    time.sleep(0.4)

def texts():
    return [n["text"] for n in nodes() if n["text"]]

if __name__ == "__main__":
    print("\n".join(texts()))
