#!/usr/bin/env python3
"""Build and record repeatable 720p emulator previews; requires adb and ffmpeg."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent.parent
PACKAGE = "dev.crown.headunit"
ACTIVITY = f"{PACKAGE}/.MainActivity"
# Time in seconds from the start of each recording, then action and arguments.
RECIPES = {
    "launcher": ("HOME", "BLUETOOTH", [(3, "tap", "Climate"), (7, "tap", "Back"), (11, "tap", "Settings")]),
    "climate": ("CLIMATE", "BLUETOOTH", [(3, "tap", "Airflow face feet"), (6, "tap", "Increase Driver temperature"), (9, "tap", "Fan speed 7"), (12, "tap", "Airflow feet windshield")]),
    "radio": ("RADIO", "BLUETOOTH", [(3, "tap", "Seek ›"), (6, "tap", "Tune +"), (9, "tap", "Band"), (12, "tap", "FM2")]),
    "carplay": ("PROJECTION", "CARPLAY", [(3, "tap", "Expand climate controls"), (6, "tap", "Airflow face feet"), (9, "tap", "Increase Driver temperature"), (12, "tap", "Collapse climate controls")]),
    "android-auto": ("PROJECTION", "ANDROID_AUTO", [(3, "xy", 60, 435), (6, "xy", 950, 440), (9, "tap", "Expand climate controls"), (12, "tap", "Airflow feet")]),
    "bluetooth": ("BT_MUSIC", "BLUETOOTH", [(3, "tap", "Next track"), (6, "tap", "Pause"), (9, "tap", "Play"), (12, "tap", "Select phone")]),
    "phone": ("BT_PHONE", "BLUETOOTH", [(3, "tap", "Phone book"), (6, "swipe", 750, 490, 750, 260), (9, "tap", "Call log"), (12, "tap", "Telephone")]),
    "audio": ("EQUALIZER", "BLUETOOTH", [(3, "tap", "Increase 63"), (6, "tap", "Headunit Fader"), (9, "tap", "Vehicle amp"), (12, "tap", "Subwoofer")]),
    "settings": ("SETTINGS", "BLUETOOTH", [(3, "tap", "Launcher settings"), (6, "swipe", 760, 600, 760, 200), (9, "swipe", 760, 200, 760, 600), (12, "tap", "Back")]),
}


def find_tool(name: str, explicit: str | None, candidates=()) -> str:
    for candidate in [explicit, shutil.which(name), *map(str, candidates)]:
        if candidate and Path(candidate).is_file():
            return candidate
    raise RuntimeError(f"{name} not found; install it or pass --{name}")


def build_environment():
    env = os.environ.copy()
    sdk = Path.home() / "Library/Android/sdk"
    if "ANDROID_HOME" not in env and sdk.is_dir():
        env["ANDROID_HOME"] = str(sdk)
    if "JAVA_HOME" not in env:
        jdks = sorted((Path.home() / "Library/CrownAndroid/tooling").glob("jdk-17*/Contents/Home"))
        if jdks:
            env["JAVA_HOME"] = str(jdks[-1])
        elif Path("/usr/libexec/java_home").exists():
            result = subprocess.run(["/usr/libexec/java_home", "-v", "17"], capture_output=True, text=True)
            if result.returncode == 0:
                env["JAVA_HOME"] = result.stdout.strip()
    return env


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", default="emulator-5554", help="ADB emulator serial")
    parser.add_argument("--adb")
    parser.add_argument("--ffmpeg")
    parser.add_argument("--output", type=Path, default=ROOT / "docs/media")
    parser.add_argument("--only", nargs="+", choices=RECIPES, help="Record selected clips")
    parser.add_argument("--skip-build", action="store_true", help="Install the existing debug APK")
    parser.add_argument("--width", type=int, default=960, help="GIF width; recordings are 1280×720")
    parser.add_argument("--fps", type=int, default=10)
    parser.add_argument("--language", choices=["en", "ja"], default="en")
    parser.add_argument("--keep-video", action="store_true", help="Also retain source MP4s")
    args = parser.parse_args()
    if args.width < 320 or args.width > 1280 or not 1 <= args.fps <= 30:
        parser.error("Use a width of 320–1280 and a frame rate of 1–30")
    env = build_environment()
    sdk = Path(env.get("ANDROID_HOME", env.get("ANDROID_SDK_ROOT", Path.home() / "Library/Android/sdk")))
    adb = find_tool("adb", args.adb, [sdk / "platform-tools/adb"])
    ffmpeg = find_tool("ffmpeg", args.ffmpeg)
    base = [adb, "-s", args.serial]

    def command(*parts, capture=False, check=True):
        return subprocess.run(base + list(parts), check=check, capture_output=capture, text=True)

    def shell(*parts):
        return command("shell", *map(str, parts), capture=True).stdout.strip()

    # Never run capture recipes against a physical vehicle/headunit.
    if shell("getprop", "ro.kernel.qemu") != "1":
        raise RuntimeError("Capture is restricted to Android emulators, not physical devices")
    if not args.skip_build:
        subprocess.run(["python3", str(ROOT / "scripts/build-vector-assets.py")], cwd=ROOT, env=env, check=True)
        subprocess.run(["python3", str(ROOT / "scripts/sync-android-assets.py")], cwd=ROOT, env=env, check=True)
        subprocess.run([str(ROOT / "android/gradlew"), "-p", str(ROOT / "android"), ":app:assembleDebug"], cwd=ROOT, env=env, check=True)
    apk = ROOT / "android/app/build/outputs/apk/debug/app-debug.apk"
    if not apk.is_file():
        raise RuntimeError("No debug APK; run without --skip-build")
    command("install", "-r", str(apk))
    shell("wm", "size", "1280x720")
    shell("wm", "density", "144")
    shell("input", "keyevent", "KEYCODE_WAKEUP")
    shell("wm", "dismiss-keyguard")
    args.output.mkdir(parents=True, exist_ok=True)

    def page(name, scenario=None):
        extras = ["--es", "preview-page", name, "--es", "preview-language", args.language]
        if scenario:
            extras += ["--es", "preview-scenario", scenario]
        shell("am", "start", "-W", "-n", ACTIVITY, *extras)

    def tree():
        shell("uiautomator", "dump", "/sdcard/toyota-preview-ui.xml")
        xml = shell("cat", "/sdcard/toyota-preview-ui.xml")
        return ET.fromstring(xml[xml.index("<?xml"):])

    def tap(label):
        for node in tree().iter("node"):
            if (node.get("content-desc") == label or node.get("text", "").casefold() == label.casefold()) and node.get("enabled") == "true":
                bounds = list(map(int, re.findall(r"\d+", node.get("bounds", ""))))
                if len(bounds) == 4 and bounds[2] > bounds[0] and bounds[3] > bounds[1]:
                    shell("input", "tap", (bounds[0]+bounds[2])//2, (bounds[1]+bounds[3])//2)
                    return
        raise RuntimeError(f"Control not found: {label!r}. Update RECIPES for the new layout.")

    old_touches = shell("settings", "get", "system", "show_touches")
    selected = args.only or list(RECIPES)
    apk_hash = hashlib.sha256(apk.read_bytes()).hexdigest()
    manifest = {"apk_sha256": apk_hash, "source": "debug emulator mocks; projection is a UI stand-in", "canvas": [1280, 720], "density": 144, "gif_width": args.width, "fps": args.fps, "language": args.language, "clips": []}
    recorder = None
    remote = "/sdcard/toyota-launcher-preview.mp4"
    try:
        shell("settings", "put", "system", "show_touches", "1")
        with tempfile.TemporaryDirectory(prefix="toyota-previews-") as temporary:
            for name in selected:
                initial, scenario, steps = RECIPES[name]
                print(f"Recording {name}…", flush=True)
                page(initial, scenario)
                tree()  # Wait until the page is drawn; also fails early on a bad launch.
                time.sleep(0.5)
                with (args.output / f"{name}.png").open("wb") as still:
                    subprocess.run(base + ["exec-out", "screencap", "-p"], stdout=still, check=True)
                shell("rm", "-f", remote)
                video = Path(temporary) / f"{name}.mp4"
                recorder = subprocess.Popen(base + ["shell", "screenrecord", "--size", "1280x720", "--bit-rate", "4000000", "--time-limit", "17", remote], stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
                started = time.monotonic()
                for second, kind, *values in steps:
                    time.sleep(max(0, started + second - time.monotonic()))
                    if recorder.poll() is not None:
                        raise RuntimeError("screenrecord exited before the recipe finished")
                    if kind == "tap":
                        tap(values[0])
                    elif kind == "xy":
                        shell("input", "tap", *values)
                    elif kind == "swipe":
                        shell("input", "swipe", *values, "450")
                _, error = recorder.communicate(timeout=25)
                if recorder.returncode:
                    raise RuntimeError(error.decode(errors="replace"))
                recorder = None
                command("pull", remote, str(video), capture=True)
                output = args.output / f"{name}.gif"
                filters = f"fps={args.fps},scale={args.width}:-1:flags=lanczos,split[a][b];[a]palettegen=stats_mode=diff[p];[b][p]paletteuse=dither=bayer:bayer_scale=3:diff_mode=rectangle"
                subprocess.run([ffmpeg, "-hide_banner", "-loglevel", "error", "-y", "-i", str(video), "-filter_complex", filters, "-loop", "0", str(output)], check=True)
                if args.keep_video:
                    shutil.copyfile(video, args.output / video.name)
                manifest["clips"].append({"file": output.name, "page": initial, "scenario": scenario, "bytes": output.stat().st_size, "apk_sha256": apk_hash})
                print(f"Saved {output.relative_to(ROOT) if output.is_relative_to(ROOT) else output} ({output.stat().st_size // 1024} KiB)", flush=True)
    finally:
        if recorder is not None:
            # Stop only the recorder started by this script, including its remote process.
            command("shell", "pkill", "-INT", "-f", "[s]creenrecord.*toyota-launcher-preview[.]mp4", capture=True, check=False)
            try:
                recorder.communicate(timeout=10)
            except subprocess.TimeoutExpired:
                recorder.terminate()
                recorder.communicate(timeout=5)
        if old_touches == "null":
            shell("settings", "delete", "system", "show_touches")
        else:
            shell("settings", "put", "system", "show_touches", old_touches)
        shell("rm", "-f", remote, "/sdcard/toyota-preview-ui.xml")
        page("HOME", "BLUETOOTH")
    # Merge metadata when regenerating only a subset of clips.
    manifest_file = args.output / "manifest.json"
    if args.only and manifest_file.exists():
        previous = json.loads(manifest_file.read_text()).get("clips", [])
        manifest["clips"] = [clip for clip in previous if clip["file"].removesuffix(".gif") not in selected] + manifest["clips"]
    manifest_file.write_text(json.dumps(manifest, indent=2) + "\n")
    print("Preview generation complete.", flush=True)


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
        raise SystemExit(f"Capture failed: {error}")
