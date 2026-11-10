#!/usr/bin/env python3
"""Verify reliability settings on an emulator; never claims actual tuner/panel behavior."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--adb', default=str(Path.home() / 'Library/Android/sdk/platform-tools/adb'))
parser.add_argument('--serial', default='emulator-5554')
parser.add_argument('--install', action='store_true')
args = parser.parse_args()
adb = [args.adb, '-s', args.serial]

def run(*values):
    return subprocess.run(adb + list(values), check=True, capture_output=True, text=True, timeout=90).stdout.strip()

def tree():
    run('shell', 'uiautomator', 'dump', '/sdcard/crown-handoff-settings.xml')
    return ET.fromstring(run('shell', 'cat', '/sdcard/crown-handoff-settings.xml'))

def names(root):
    return {node.get(attribute, '') for node in root.iter('node') for attribute in ('text', 'content-desc')}

def page(name):
    run('shell', 'am', 'start', '-W', '-n', 'dev.crown.headunit/.MainActivity',
        '--es', 'preview-page', name, '--es', 'preview-scenario', 'BLUETOOTH', '--es', 'preview-language', 'en')

if run('shell', 'getprop', 'ro.kernel.qemu') != '1':
    parser.error('Verification is restricted to an emulator')
apk = ROOT / 'android/app/build/outputs/apk/debug/app-debug.apk'
if args.install:
    run('install', '--no-streaming', '-r', str(apk))
installed_path = run('shell', 'pm', 'path', 'dev.crown.headunit').splitlines()[0].removeprefix('package:')
installed_hash = run('shell', 'sha256sum', installed_path).split()[0]
assert installed_hash == hashlib.sha256(apk.read_bytes()).hexdigest(), 'Install the current debug APK with --install'

page('RADIO_SETTINGS')
found = set()
expected = {'Allow stereo', 'RECEPTION', 'TRAFFIC RECEPTION', 'RECEIVED PROGRAMME',
            'Stereo status unavailable', 'Traffic status unavailable', 'Programme status unavailable'}
for _ in range(14):
    found.update(names(tree()))
    if expected <= found:
        break
    run('shell', 'input', 'swipe', '1100', '550', '1100', '350', '800')
assert expected <= found, expected - found

page('DISPLAY_SETTINGS')
for _ in range(5):
    root = tree()
    button = next((node for node in root.iter('node') if node.get('text') == 'SCREEN OFF'), None)
    if button is not None:
        break
    run('shell', 'input', 'swipe', '1100', '550', '1100', '180', '300')
else:
    raise AssertionError('Screen off control missing')
x1, y1, x2, y2 = map(int, re.findall(r'\d+', button.get('bounds')))
run('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))
assert 'SCREEN OFF' in names(tree()), 'Screen off replaced the page with a simulated blank view'

result = {'scope': 'Emulator settings only; no actual panel or tuner claim',
          'debug_apk_sha256': installed_hash,
          'radio_feedback_rows': True, 'unavailable_reception_truthful': True, 'screen_off_keeps_page': True}
output = ROOT / 'android/docs/handoff-reliability-emulator-results.json'
output.write_text(json.dumps(result, indent=2) + '\n')
print(f'Passed radio reception rows and panel page preservation. {output}')
