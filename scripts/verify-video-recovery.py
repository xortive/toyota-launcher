#!/usr/bin/env python3
"""Verify synthetic socket recovery and actual emulator GAL/MediaCodec; no phone success claimed."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import time
import uuid

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--serial', default='emulator-5554')
parser.add_argument('--adb', default=str(Path.home() / 'Library/Android/sdk/platform-tools/adb'))
parser.add_argument('--factory-apk', type=Path, required=True)
parser.add_argument('--decoder-sample', type=Path, required=True)
parser.add_argument('--install', action='store_true')
args = parser.parse_args()
adb = [args.adb, '-s', args.serial]

def run(*values):
    return subprocess.run(adb + list(values), check=True, capture_output=True, text=True, timeout=45).stdout.strip()

if run('shell', 'getprop', 'ro.kernel.qemu') != '1':
    parser.error('Video recovery verification is restricted to an emulator')
apk = ROOT / 'android/app/build/outputs/apk/debug/app-debug.apk'
if args.install:
    run('install', '--no-streaming', '-r', str(apk))
installed = run('shell', 'pm', 'path', 'dev.crown.headunit').splitlines()[0].removeprefix('package:')
digest = run('shell', 'sha256sum', installed).split()[0]
assert digest == hashlib.sha256(apk.read_bytes()).hexdigest(), 'Install the current debug build with --install'

request = uuid.uuid4().hex
run('shell', 'am', 'start', '-n', 'dev.crown.headunit/.VideoRecoveryProbeActivity', '--es', 'requestId', request)
deadline = time.monotonic() + 30
while time.monotonic() < deadline:
    result = subprocess.run(adb + ['shell', 'run-as', 'dev.crown.headunit', 'cat', 'files/video-recovery-probe.json'],
                            capture_output=True, text=True, timeout=10)
    try:
        report = json.loads(result.stdout)
        if report.get('requestId') == request:
            break
    except (ValueError, TypeError):
        pass
    time.sleep(.5)
else:
    raise AssertionError('Socket recovery probe did not finish')
for key in ('success', 'replacementWithinGrace', 'unreplacedEofOriginalAttempt', 'closeAndRebind'):
    assert report[key], report
report['debug_apk_sha256'] = digest
(ROOT / 'android/docs/video-recovery-emulator-results.json').write_text(json.dumps(report, indent=2) + '\n')
print('Synthetic CarPlay EOF/replacement/rebind passed', flush=True)

output = ROOT / 'android/docs/android-auto-video-regression.json'
result = subprocess.run([sys.executable, str(ROOT / 'scripts/probe-android-auto.py'), '--adb', args.adb,
                         '--serial', args.serial, '--factory-apk', str(args.factory_apk), '--wireless',
                         '--decoder-sample', str(args.decoder_sample), '--output', str(output)],
                        capture_output=True, text=True, timeout=60)
if result.returncode:
    print(result.stdout)
    print(result.stderr)
    raise AssertionError('GAL/decoder probe failed')
report = json.loads(output.read_text())
for key in ('success', 'decoderRendered', 'hiddenVideoAck', 'surfaceRecreatedRendered', 'closedVideoAck',
            'normalVideoLifecycleNoFailure', 'decoderFailureReported'):
    assert report[key], key
assert report['phoneConnected'] is False
report['debug_apk_sha256'] = digest
output.write_text(json.dumps(report, indent=2) + '\n')
print('GAL/JNI, actual rendering, hidden/closed ACK, surface recreation and bounded failure passed; phoneConnected=false')
