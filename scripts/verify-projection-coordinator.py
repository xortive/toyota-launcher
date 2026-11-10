#!/usr/bin/env python3
"""Exercise every projection status on a debug emulator; never simulates hardware success."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import time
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

if run('shell', 'getprop', 'ro.kernel.qemu') != '1':
    parser.error('Verification is restricted to an Android emulator')
if args.install:
    run('install', '--no-streaming', '-r', str(ROOT / 'android/app/build/outputs/apk/debug/app-debug.apk'))

run('shell', 'am', 'force-stop', 'dev.crown.headunit')
run('shell', 'run-as', 'dev.crown.headunit', 'rm', '-f', 'files/projection-coordinator-probe.json')
run('shell', 'am', 'start', '-n', 'dev.crown.headunit/.ProjectionCoordinatorProbeActivity')
for attempt in range(20):
    result = subprocess.run(adb + ['shell', 'run-as', 'dev.crown.headunit', 'cat', 'files/projection-coordinator-probe.json'], capture_output=True, text=True, timeout=10)
    if result.returncode == 0:
        probe = json.loads(result.stdout)
        break
    time.sleep(0.1)
else:
    raise AssertionError('Projection preflight did not return a report')
assert all(probe.get(key) for key in ('binder109', 'native105Actions', 'nativeDiagnosticsRedacted', 'phoneCapabilityParcel', 'callStateParcel', 'hotspotBundle', 'bluetoothWritePayload', 'bluetoothControl', 'returnHome', 'nowPlayingBundle', 'nowPlayingReady', 'nativeCommandOrder', 'brandingParcel', 'wiredPreflightParcel', 'wiredPreflightFallback', 'bluetoothBootstrapReplay', 'driverSideParcel', 'bluetoothStateParcel', 'bluetoothDataParcel', 'wifiUnchanged', 'tetherCallbackLinkage')), probe
assert not probe['privilegedAccess'], 'Ordinary emulator must report missing privileged provisioning'
provisioning = run('shell', 'am', 'broadcast', '-n', 'dev.crown.headunit/.projection.ProjectionProvisioningReceiver')
assert 'result=1' in provisioning and 'NETWORK_STACK' in provisioning, provisioning
probe['provisioning_receiver_rejected_cleanly'] = True
output = {'scope': 'Debug emulator UI, Binder framing and capability rejection; no phone or privileged AP success claimed',
          'binder_and_setup': probe, 'phases': []}
phases = ('IDLE', 'PREPARING_RECEIVER', 'WAITING_FOR_PHONE', 'PREPARING_WIFI', 'NEGOTIATING', 'CONNECTED', 'STOPPING', 'RETRYING', 'FAILED')

def tree():
    run('shell', 'uiautomator', 'dump', '/sdcard/crown-projection.xml')
    return ET.fromstring(run('shell', 'cat', '/sdcard/crown-projection.xml'))

def descriptions(root):
    return [node.get('content-desc', '') for node in root.iter('node')]

for phase in phases:
    run('shell', 'am', 'start', '-W', '-n', 'dev.crown.headunit/.MainActivity', '--es', 'preview-page', 'PROJECTION',
        '--es', 'preview-scenario', 'CARPLAY', '--es', 'preview-projection-phase', phase)
    root = tree(); names = descriptions(root)
    assert 'Increase Passenger temperature' in names and 'Increase Driver temperature' in names, (phase, names)
    assert ('RETRY' in names) == (phase == 'FAILED'), (phase, names)
    status = next((name for name in names if name.startswith(('CONNECTING.', 'CONNECTION FAILED.', 'WAITING FOR PHONE.', 'RETRYING.', 'DISCONNECTING.', 'LINK PHONE.'))), None)
    assert phase == 'CONNECTED' or status, (phase, names)
    output['phases'].append({'phase': phase, 'status': status, 'climate_present': True, 'retry': 'RETRY' in names})

# Retry changes progress immediately; passenger climate control still responds on the failed screen.
root = tree(); before = next(name for name in descriptions(root) if name.startswith('Passenger temperature'))
run('shell', 'input', 'tap', '356', '680')
assert before != next(name for name in descriptions(tree()) if name.startswith('Passenger temperature'))
retry = next(node for node in root.iter('node') if node.get('content-desc') == 'RETRY')
x1, y1, x2, y2 = map(int, re.findall(r'\d+', retry.get('bounds')))
run('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))
names = descriptions(tree()); assert 'RETRY' not in names and any('Preparing phone receiver' in name for name in names), names
output['retry_immediate'] = True; output['climate_interactive'] = True

# Phone-side factory warnings are advisories: show the fix while negotiation remains active.
feedback = {-2: 'CarPlay communication interrupted. Reconnecting.',
            -1: 'CarPlay reports that this iPhone’s iOS version is unsupported. Check for an iOS update.',
            0: 'Check the Bluetooth settings on your iPhone to allow CarPlay.'}
output['phone_feedback'] = []
for value in (-2, -1, 0, 1):
    run('shell', 'am', 'start', '-W', '-n', 'dev.crown.headunit/.MainActivity', '--es', 'preview-page', 'PROJECTION',
        '--es', 'preview-scenario', 'CARPLAY', '--es', 'preview-projection-phase', 'NEGOTIATING',
        '--ei', 'preview-phone-capability', str(value))
    root = tree(); names = descriptions(root)
    rendered = '\n'.join(node.get(attribute, '') for node in root.iter('node') for attribute in ('text', 'content-desc'))
    if value in feedback:
        assert feedback[value] in rendered, (value, rendered)
    else:
        assert all(message not in rendered for message in feedback.values()), rendered
    heading = 'CHECK PHONE.' if value in feedback else 'CONNECTING.'
    assert 'RETRY' not in names and any(name.startswith(heading) for name in names), (value, names)
    assert 'Increase Passenger temperature' in names and 'Increase Driver temperature' in names, names
    output['phone_feedback'].append({'state': value, 'advisory_visible': value in feedback,
                                     'negotiation_unchanged': True, 'climate_present': True})

# Now Playing uses the Bluetooth-audio layout and keeps projection separate from navigation.
def tap(description):
    node = next(node for node in tree().iter('node') if node.get('content-desc') == description)
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds')))
    run('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))

run('shell', 'am', 'start', '-W', '-n', 'dev.crown.headunit/.MainActivity', '--es', 'preview-page', 'NOW_PLAYING',
    '--es', 'preview-scenario', 'CARPLAY', '--es', 'preview-language', 'en')
names = descriptions(tree())
assert all(name in names for name in ('Artist Fleetwood Mac', 'Title Dreams', 'Album Rumours', 'Pause', 'Open CarPlay', 'Home')), names
assert 'Increase Passenger temperature' in names and 'Increase Driver temperature' in names, names
tap('Pause'); assert 'Play' in descriptions(tree())
tap('Open CarPlay'); names = descriptions(tree())
assert 'Title Dreams' not in names and 'Increase Passenger temperature' in names, names
# Native return-to-interface explicitly takes Home precedence over a projection route.
run('shell', 'am', 'start', '-W', '-n', 'dev.crown.headunit/.MainActivity', '--es', 'preview-page', 'PROJECTION', '--ez', 'returnHome', 'true')
names = descriptions(tree())
assert 'Open CarPlay Now Playing' in names and 'Title Dreams' not in names, names
tap('Open CarPlay Now Playing'); assert 'Title Dreams' in descriptions(tree())
tap('Home'); assert 'Open CarPlay Now Playing' in descriptions(tree())
run('shell', 'am', 'start', '-W', '-n', 'dev.crown.headunit/.MainActivity', '--es', 'preview-page', 'NOW_PLAYING', '--ez', 'preview-now-playing-empty', 'true')
names = descriptions(tree())
assert 'Title No track information' in names and 'Title Dreams' not in names, names
output['now_playing'] = {'metadata_fields': True, 'play_pause': True, 'open_projection': True,
                         'native_return_home': True, 'home_tile': True, 'empty_metadata': True, 'climate_present': True}

report = ROOT / 'android/docs/projection-coordinator-emulator-results.json' 
report.write_text(json.dumps(output, indent=2) + '\n')
print(f'Passed {len(phases)} phases, Retry, climate, Now Playing, Binder framing and privileged preflight. {report}')
