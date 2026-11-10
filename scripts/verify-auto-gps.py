#!/usr/bin/env python3
"""Check GPS framework lifecycle with synthetic callbacks, never a physical location or phone."""
import argparse,hashlib,json,subprocess,time
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'));p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
def run(*args):return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:');digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
run('shell','am','force-stop','dev.crown.headunit');run('shell','run-as','dev.crown.headunit','rm','-f','files/auto-gps-probe.json')
run('shell','am','start','-W','-n','dev.crown.headunit/.AutoGpsProbeActivity')
deadline=time.monotonic()+20
while time.monotonic()<deadline:
 result=subprocess.run(adb+['shell','run-as','dev.crown.headunit','cat','files/auto-gps-probe.json'],capture_output=True,text=True,timeout=10)
 if result.returncode==0:
  report=json.loads(result.stdout);break
 time.sleep(.25)
else:raise AssertionError('No fresh GPS report')
run('shell','am','force-stop','dev.crown.headunit')
assert report.get('success'),report
for key in ['platformRegistered','copiedFixAndInvalidOptionalFieldsRemoved','staleFixRejected','oldRegistrationQueueRejected','closedQueueRejected','listenersAndReceiverRemoved','deniedPermissionDoesNotRegisterOrAdvertiseGps','foregroundTypeAndOwnerLease']:assert report.get(key),key
report['debug_apk_sha256']=digest
path=ROOT/'android/docs/auto-gps-emulator-results.json';path.write_text(json.dumps(report,indent=2)+'\n')
print(f'Passed GPS registration, validation, lifecycle, permission and foreground-owner checks. {path}')
