#!/usr/bin/env python3
"""Sign Crown for the verified AOSP-test-platform CC3L; never changes the device."""
import argparse
import base64
import hashlib
import os
from pathlib import Path
import ssl
import subprocess
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
EXPECTED = 'c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8'
parser = argparse.ArgumentParser(description=__doc__)
firmware = parser.add_mutually_exclusive_group(required=True)
firmware.add_argument('--serial', help='CC3L ADB serial; its framework certificate must match')
firmware.add_argument('--framework-apk', type=Path, help='Captured CC3L framework-res.apk whose certificate must match the signing key')
parser.add_argument('--key-directory', type=Path, help='Existing platform.x509.pem and platform.pk8 directory; certificate must match the firmware')
parser.add_argument('--adb', default=str(Path.home() / 'Library/Android/sdk/platform-tools/adb'))
parser.add_argument('--apksigner', default=str(Path.home() / 'Library/Android/sdk/build-tools/35.0.0/apksigner'))
parser.add_argument('--java-home', default=os.environ.get('JAVA_HOME') or str(Path.home() / 'Library/CrownAndroid/tooling/jdk-17.0.20.1+1/Contents/Home'))
parser.add_argument('--variant', choices=('release', 'debug'), default='release',
                    help='Build variant to sign: release for the car, debug for probe sessions')
parser.add_argument('--apk', type=Path, help='Input APK; defaults to the Gradle output of --variant')
parser.add_argument('--output', type=Path, help='Signed APK; defaults to outputs/apk/platform-VARIANT/Crown-platform-VARIANT.apk')
args = parser.parse_args()
outputs = ROOT / 'android/app/build/outputs/apk'
args.apk = args.apk or outputs / args.variant / ('app-release-unsigned.apk' if args.variant == 'release' else 'app-debug.apk')
args.output = args.output or outputs / f'platform-{args.variant}/Crown-platform-{args.variant}.apk'
if not args.apk.is_file():
    parser.error(f'Build the input APK first: {args.apk}')
if args.apk.resolve() == args.output.resolve():
    parser.error('Output must be separate from the input APK')
env = dict(os.environ, JAVA_HOME=args.java_home)

def run(command):
    return subprocess.run(command, check=True, capture_output=True, text=True, env=env, timeout=90).stdout

def verify(apk):
    report = run([args.apksigner, 'verify', '--print-certs', str(apk)])
    if 'certificate SHA-256 digest: ' + EXPECTED not in report:
        raise SystemExit('Certificate mismatch: refusing to sign for this firmware')

with tempfile.TemporaryDirectory(prefix='crown-platform-') as directory:
    folder = Path(directory)
    framework = args.framework_apk or folder / 'framework-res.apk'
    if args.framework_apk:
        if not framework.is_file():
            parser.error('Captured framework APK is missing')
    else:
        run([args.adb, '-s', args.serial, 'pull', '/system/framework/framework-res.apk', str(framework)])
    verify(framework)
    # Public AOSP development key; only used after checking the actual device certificate.
    key_folder = args.key_directory or folder
    for name in ('platform.x509.pem', 'platform.pk8'):
        if args.key_directory:
            if not (key_folder / name).is_file():
                parser.error('Cached platform signing material is missing')
        else:
            url = 'https://android.googlesource.com/platform/build/+/refs/heads/android10-release/target/product/security/' + name + '?format=TEXT'
            value = base64.b64decode(urllib.request.urlopen(url, timeout=30).read(), validate=True)
            path = folder / name
            path.write_bytes(value)
            path.chmod(0o600)
    certificate = ssl.PEM_cert_to_DER_cert((key_folder / 'platform.x509.pem').read_text())
    if hashlib.sha256(certificate).hexdigest() != EXPECTED:
        raise SystemExit('Platform certificate does not match the verified firmware')
    args.output.parent.mkdir(parents=True, exist_ok=True)
    run([args.apksigner, 'sign', '--key', str(key_folder / 'platform.pk8'), '--cert', str(key_folder / 'platform.x509.pem'),
         '--out', str(args.output), str(args.apk)])
    verify(args.output)
print(f'Platform-signed APK verified: {args.output}')
print('Future updates must use this signing certificate; install with adb install -r.')
if args.variant == 'debug':
    print('After the probe session, reinstall Crown-platform-release.apk so the car runs the release build.')
