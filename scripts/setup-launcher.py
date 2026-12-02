#!/usr/bin/env python3
"""Provision an installed Crown launcher once using an authorized ADB connection."""
import argparse
import pathlib
import subprocess

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--adb', default=str(pathlib.Path.home() / 'Library/Android/sdk/platform-tools/adb'))
parser.add_argument('--serial', required=True, help='Headunit ADB serial, such as its IP:port')
parser.add_argument('--apk', type=pathlib.Path, help='Install this Crown APK with adb install -r before verifying or configuring the headunit')
parser.add_argument('--compile', action=argparse.BooleanOptionalAction, default=True,
                    help='After --apk installs, compile Crown ahead of time with cmd package compile -m speed -f')
parser.add_argument('--verify-projection', action='store_true', help='Only verify installed privileged SoftAP/tethering access; do not change Home or packages')
parser.add_argument('--restore-stock', action='store_true', help='Stop Crown, enable Car Link, and restore the CC3L factory Home app')
args = parser.parse_args()
if args.apk and args.restore_stock:
    parser.error('--apk cannot be combined with --restore-stock')
if args.apk and not args.apk.is_file():
    parser.error('APK file does not exist')
adb = [args.adb, '-s', args.serial]

def run(*values, timeout=90):
    result = subprocess.run(adb + list(values), check=True, text=True, capture_output=True, timeout=timeout)
    return result.stdout.strip()

run('get-state')
if args.apk:
    print(run('install', '--no-streaming', '-r', str(args.apk.resolve()), timeout=300))
    if args.compile:
        print(run('shell', 'cmd', 'package', 'compile', '-m', 'speed', '-f', 'dev.crown.headunit', timeout=600))
        # A process started before compilation keeps running the old code, so restart on the compiled code.
        run('shell', 'am', 'force-stop', 'dev.crown.headunit')

def verify_projection():
    # The force-stop after compilation leaves Crown in the stopped state, which broadcasts skip by default.
    result = run('shell', 'am', 'broadcast', '--include-stopped-packages', '-n',
                 'dev.crown.headunit/.projection.ProjectionProvisioningReceiver')
    if 'result=0' not in result or 'Privileged SoftAP/tethering preflight passed' not in result:
        raise SystemExit('Projection provisioning check failed. On Android 10, NETWORK_STACK requires the matching '
                         'platform signing certificate. Tethering also needs TETHER_PRIVILEGED, WRITE_SETTINGS '
                         'and OVERRIDE_WIFI_CONFIG.\n' + result)
    print('Verified privileged SoftAP/tethering APIs without changing Wi-Fi.')

if args.verify_projection:
    verify_projection()
elif args.restore_stock:
    run('shell', 'am', 'force-stop', 'dev.crown.headunit')
    print(run('shell', 'pm', 'enable', '--user', '0', 'com.syu.carlink'))
    print(run('shell', 'cmd', 'package', 'set-home-activity', '--user', '0', 'com.android.launcher8/.Launcher'))
    print(run('shell', 'am', 'start', '-n', 'com.syu.carlink/.MainActivity'))
    print('Stock projection restored. Crown climate/call popup preferences remain as configured.')
else:
    for package in ('dev.crown.headunit', 'com.syu.carlink'):
        if not run('shell', 'pm', 'path', package).startswith('package:'):
            raise SystemExit(f'{package} is not installed on this headunit')
    verify_projection()
    print(run('shell', 'cmd', 'package', 'set-home-activity', '--user', '0', 'dev.crown.headunit/.MainActivity'))
    run('shell', 'setprop', 'persist.syu.isshowouttemp', 'true')
    run('shell', 'appops', 'set', 'dev.crown.headunit', 'SYSTEM_ALERT_WINDOW', 'allow')
    run('shell', 'dumpsys', 'deviceidle', 'whitelist', '+dev.crown.headunit')
    print(run('shell', 'pm', 'disable-user', '--user', '0', 'com.syu.carlink'))
    print(run('shell', 'am', 'start', '-n', 'dev.crown.headunit/.MainActivity'))
    print('Crown configured. Connect the iPhone by USB and open Phone. Runtime operation needs no ADB connection.')
