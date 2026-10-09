#!/usr/bin/env python3
"""Run the debug receiver gate in Crown's ordinary Android UID, not shell/root UID."""
import argparse
import json
import pathlib
import subprocess
import time

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--adb', default=str(pathlib.Path.home() / 'Library/Android/sdk/platform-tools/adb'))
parser.add_argument('--serial', default='192.168.1.134:5555')
parser.add_argument('--mode', choices=('access', 'socket', 'ownership', 'session'), default='access')
parser.add_argument('--output', type=pathlib.Path)
parser.add_argument('--ordinary-kill', action='store_true', help='Test Android background kill API in disconnected ownership mode')
args = parser.parse_args()
if args.ordinary_kill and args.mode != 'ownership':
    parser.error('--ordinary-kill requires --mode ownership')
adb = [args.adb, '-s', args.serial]
if args.mode == 'session':
    subprocess.run(adb + ['shell', 'am', 'start', '-f', '0x18000000', '-n', 'dev.crown.headunit/.ProjectionSessionProbeActivity'], check=True)
    print('Session test opened. Disconnect the phone before launch; connect it after configuration. End test returns to stock Car Link.')
else:
    subprocess.run(adb + ['shell', 'run-as', 'dev.crown.headunit', 'rm', '-f', 'files/projection-probe.json'], check=True)
    command = adb + ['shell', 'am', 'start', '-f', '0x18000000', '-n', 'dev.crown.headunit/.ProjectionProbeActivity']
    if args.mode == 'socket':
        command += ['--ez', 'socketOnly', 'true']
    elif args.mode == 'ownership':
        command += ['--ez', 'ownership', 'true']
        if args.ordinary_kill:
            command += ['--ez', 'ordinaryKill', 'true']
    subprocess.run(command, check=True)
    for _ in range(30):
        result = subprocess.run(adb + ['shell', 'run-as', 'dev.crown.headunit', 'cat', 'files/projection-probe.json'], capture_output=True, text=True)
        if result.returncode == 0:
            report = json.loads(result.stdout)
            rendered = json.dumps(report, indent=2) + '\n'
            if args.output:
                args.output.write_text(rendered)
            print(rendered, end='')
            break
        time.sleep(0.2)
    else:
        raise SystemExit('No report received from Crown; inspect activity and crash logs.')
