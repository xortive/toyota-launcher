#!/usr/bin/env python3
"""Check factory Android Auto JNI/configuration without a phone or any USB control transfers."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import time
import uuid

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--serial", required=True)
parser.add_argument("--adb", default=shutil.which("adb") or str(Path.home()/"Library/Android/sdk/platform-tools/adb"))
parser.add_argument("--factory-apk", type=Path, help="Local CarLink APK for emulator-only contract testing; never added to this repository")
parser.add_argument("--output", type=Path)
parser.add_argument("--wireless", action="store_true", help="Check wireless discovery messages, Wi-Fi GAL endpoint and real loopback TCP transport; no Bluetooth or hotspot changes")
parser.add_argument("--deny-gps", action="store_true", help="Simulate denied GPS permission in the session context without changing Android permission grants")
parser.add_argument("--switch-flush", action="store_true", help="Test response-before-MD_BYEBYE shutdown on captured JNI; no phone switch")
parser.add_argument("--decoder-sample", type=Path, help="Optional single-frame 1280x720 Annex B H.264 sample to check MediaCodec rendering")
args = parser.parse_args()
base = [args.adb, "-s", args.serial]

def adb(*command):
    return subprocess.check_output(base + list(command), text=True).strip()

extras = ["--ez", "wireless", "true"] if args.wireless else []
if args.deny_gps:
    extras += ["--ez", "denyGps", "true"]
if args.switch_flush:
    extras += ["--ez", "switchFlush", "true"]
if args.factory_apk:
    if adb("shell", "getprop", "ro.kernel.qemu") != "1":
        parser.error("--factory-apk is only allowed on an emulator; real units use their installed receiver")
    remote = "/data/local/tmp/toyota-auto-oem.apk"
    adb("push", "-a", str(args.factory_apk.resolve()), remote)
    adb("shell", "chmod", "444", remote)
    extras += ["--es", "apk", remote]
if args.decoder_sample:
    remote_video = "/data/local/tmp/toyota-auto-decoder.h264"
    adb("push", str(args.decoder_sample.resolve()), remote_video)
    adb("shell", "chmod", "444", remote_video)
    extras += ["--es", "video", remote_video]
request = uuid.uuid4().hex
adb("shell", "am", "start", "-n", "dev.crown.headunit/.AndroidAutoProbeActivity", "--es", "requestId", request, *extras)
deadline = time.monotonic() + 30
while time.monotonic() < deadline:
    result = subprocess.run(base + ["shell", "run-as", "dev.crown.headunit", "cat", "files/android-auto-probe.json"], capture_output=True, text=True)
    try:
        report = json.loads(result.stdout)
        if report.get("requestId") == request:
            installed = adb("shell", "pm", "path", "dev.crown.headunit").splitlines()[0].removeprefix("package:")
            report["launcher_apk_sha256"] = adb("shell", "sha256sum", installed).split()[0]
            if args.factory_apk:
                report["receiver"] = "captured CarLink Java/JNI (emulator override)"
                report["factory_apk_sha256"] = hashlib.sha256(args.factory_apk.read_bytes()).hexdigest()
            text = json.dumps(report, indent=2) + "\n"
            if args.output:
                args.output.parent.mkdir(parents=True, exist_ok=True)
                args.output.write_text(text)
            print(text, end="")
            raise SystemExit(0 if report.get("success") else 1)
    except (json.JSONDecodeError, ValueError):
        pass
    time.sleep(0.5)
raise SystemExit("Android Auto probe timed out; inspect adb logcat -s ToyotaAutoProbe AndroidRuntime")
