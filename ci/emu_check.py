#!/usr/bin/env python3
"""Drive Wodooh on a booted emulator: open a photo, run the model, save, screenshot.

Fatal (fails the job): the app does not launch, the enhance never finishes,
a FATAL EXCEPTION or ANR appears, or the process dies.
"""
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.wodooh.app"
ACT = f"{PKG}/.MainActivity"
SAMPLE = os.environ.get("SAMPLE", "ci/sample.jpg")
OUT = "screenshots"
os.makedirs(OUT, exist_ok=True)

results = {"steps": {}, "fatal": [], "warnings": []}


def run(cmd, check=False):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if check and r.returncode != 0:
        raise SystemExit(f"command failed: {' '.join(cmd)}\n{r.stdout}\n{r.stderr}")
    return r.stdout + r.stderr


def adb(*args, check=False):
    return run(["adb", *args], check=check)


def shot(name):
    adb("shell", "screencap", "-p", "/sdcard/shot.png")
    adb("pull", "/sdcard/shot.png", f"{OUT}/{name}")
    print("shot", name)


def ui_nodes():
    for _ in range(5):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        xml = adb("shell", "cat", "/sdcard/ui.xml")
        if "<hierarchy" in xml:
            try:
                root = ET.fromstring(xml)
            except ET.ParseError:
                time.sleep(1)
                continue
            nodes = []
            for n in root.iter("node"):
                m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", n.get("bounds") or "")
                if not m:
                    continue
                x1, y1, x2, y2 = (int(v) for v in m.groups())
                nodes.append({
                    "text": n.get("text") or "",
                    "desc": n.get("content-desc") or "",
                    "x": (x1 + x2) // 2,
                    "y": (y1 + y2) // 2,
                })
            return nodes
        time.sleep(1)
    return []


def find(nodes, needle):
    for n in nodes:
        if needle in n["text"] or needle in n["desc"]:
            return n
    return None


def fatal(reason):
    results["fatal"].append(reason)
    print("FATAL:", reason)


def main():
    # a photo for the app to open (debug builds pick this up on launch).
    # Android 11 blocks adb from writing into Android/data, so push to /data/local/tmp
    # and copy it in as the app's own uid.
    adb("push", SAMPLE, "/data/local/tmp/sample.jpg", check=True)
    adb("shell", "run-as", PKG, "mkdir", "-p", f"/sdcard/Android/data/{PKG}/files", check=True)
    adb("shell", "run-as", PKG, "cp", "/data/local/tmp/sample.jpg",
        f"/sdcard/Android/data/{PKG}/files/sample.jpg", check=True)
    adb("shell", "run-as", PKG, "ls", "-l", f"/sdcard/Android/data/{PKG}/files")

    adb("logcat", "-c")
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-W", "-n", ACT, check=True)
    time.sleep(5)
    shot("01_editor_loaded.png")

    nodes = ui_nodes()
    results["steps"]["editor_opened"] = bool(nodes)
    if not nodes:
        fatal("no UI nodes after launch")

    btn = find(nodes, "حسّن الصورة")
    if btn is None:
        # the sample may not have been picked up: open the picker and report it
        fatal("enhance button not found on the editor screen")
        print(json.dumps(results, indent=2))
        return 1
    adb("shell", "input", "tap", str(btn["x"]), str(btn["y"]))
    print("tapped enhance")

    deadline = time.time() + 300
    saved_seen = False
    last_shot = 0
    while time.time() < deadline:
        time.sleep(5)
        nodes = ui_nodes()
        if find(nodes, "حفظ") is not None:
            saved_seen = True
            break
        if time.time() - last_shot > 25:
            shot("02_progress.png")
            last_shot = time.time()

    results["steps"]["enhance_finished"] = saved_seen
    shot("03_result.png")
    if not saved_seen:
        fatal("enhance did not finish within 300s")

    nodes = ui_nodes()
    save_btn = find(nodes, "حفظ")
    if save_btn is not None:
        adb("shell", "input", "tap", str(save_btn["x"]), str(save_btn["y"]))
        time.sleep(4)
        shot("04_saved.png")
        listing = adb("shell", "content", "query", "--uri",
                      "content://media/external/images/media",
                      "--projection", "_display_name")
        results["steps"]["saved_to_gallery"] = "wodooh-" in listing
        if "wodooh-" not in listing:
            fatal("no wodooh image in MediaStore after save")
    else:
        fatal("save button missing after enhance")

    pid = adb("shell", "pidof", PKG).strip()
    results["steps"]["process_alive"] = bool(pid)
    if not pid:
        fatal("app process died")

    log = adb("logcat", "-d")
    for line in log.splitlines():
        if ("FATAL EXCEPTION" in line or "ANR in" in line) and PKG in line:
            fatal(line.strip())
    print(json.dumps(results, indent=2))
    return 1 if results["fatal"] else 0


if __name__ == "__main__":
    sys.exit(main())
