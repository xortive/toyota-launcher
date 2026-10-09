#!/usr/bin/env python3
"""Provision an installed Crown launcher once using an authorized ADB connection."""
import argparse
import pathlib
import subprocess

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--adb', default=str(pathlib.Path.home() / 'Library/Android/sdk/platform-tools/adb'))
parser.add_argument('--serial', required=True, help='Headunit ADB serial, such as its IP:port')
parser.add_argument('--apk', type=pathlib.Path, help='Install this Crown APK before configuring the headunit')
parser.add_argument('--restore-stock', action='store_true', help='Stop Crown, enable Car Link, and restore the CC3L factory Home app')
args = parser.parse_args()
adb = [args.adb, '-s', args.serial]

def run(*values):
    result = subprocess.run(adb + list(values), check=True, text=True, capture_output=True, timeout=90)
    return result.stdout.strip()

run('get-state')
if args.restore_stock:
    run('shell', 'am', 'force-stop', 'dev.crown.headunit')
    print(run('shell', 'pm', 'enable', '--user', '0', 'com.syu.carlink'))
    print(run('shell', 'cmd', 'package', 'set-home-activity', '--user', '0', 'com.android.launcher8/.Launcher'))
    print(run('shell', 'am', 'start', '-n', 'com.syu.carlink/.MainActivity'))
    print('Stock projection restored. Crown climate/call popup preferences remain as configured.')
else:
    if args.apk:
        if not args.apk.is_file():
            parser.error('APK file does not exist')
        print(run('install', '-r', str(args.apk.resolve())))
    for package in ('dev.crown.headunit', 'com.syu.carlink'):
        if not run('shell', 'pm', 'path', package).startswith('package:'):
            raise SystemExit(f'{package} is not installed on this headunit')
    print(run('shell', 'cmd', 'package', 'set-home-activity', '--user', '0', 'dev.crown.headunit/.MainActivity'))
    run('shell', 'setprop', 'persist.syu.isshowouttemp', 'true')
    run('shell', 'appops', 'set', 'dev.crown.headunit', 'SYSTEM_ALERT_WINDOW', 'allow')
    run('shell', 'dumpsys', 'deviceidle', 'whitelist', '+dev.crown.headunit')
    print(run('shell', 'pm', 'disable-user', '--user', '0', 'com.syu.carlink'))
    print(run('shell', 'am', 'start', '-n', 'dev.crown.headunit/.MainActivity'))
    print('Crown configured. Connect the iPhone by USB and open Phone. Runtime operation needs no ADB connection.')
