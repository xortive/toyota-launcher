#!/usr/bin/env python3
"""Captured Java RDS callback and synthetic tuner contract; no radio JNI/power operations."""
import argparse,hashlib,json,subprocess,time,uuid
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'))
p.add_argument('--factory-apk',type=Path,required=True);p.add_argument('--install',action='store_true')
a=p.parse_args();base=[a.adb,'-s',a.serial]
def run(*args):return subprocess.run(base+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
installed=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:')
digest=run('shell','sha256sum',installed).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
remote='/data/local/tmp/crown-radio-callback.apk'
run('push',str(a.factory_apk.resolve()),remote);run('shell','chmod','444',remote)
request=uuid.uuid4().hex
run('shell','am','start','-n','dev.crown.headunit/.RadioRdsProbeActivity','--es','apk',remote,'--es','requestId',request)
deadline=time.monotonic()+30
while time.monotonic()<deadline:
 result=subprocess.run(base+['shell','run-as','dev.crown.headunit','cat','files/radio-rds-probe.json'],capture_output=True,text=True,timeout=10)
 try:
  report=json.loads(result.stdout)
  if report.get('requestId')==request:break
 except json.JSONDecodeError:pass
 time.sleep(.25)
else:raise AssertionError('No fresh RDS probe result')
assert report.get('success'),report
for key in ['capturedCallbackIdsAndAfWithoutStockApplication','burstCoalescesLatestPerEvent','queuedOldGenerationDiscarded','retiredNativeCallbacksDiscarded','unrelatedHandlerMessagePreserved','controllerAfSwitchRefreshesWithoutRetuning','sourceRetiresCallbackOwner']:assert report.get(key),key
report.update({'debug_apk_sha256':digest,'factory_apk_sha256':hashlib.sha256(a.factory_apk.read_bytes()).hexdigest()})
path=ROOT/'android/docs/radio-rds-emulator-results.json';path.write_text(json.dumps(report,indent=2)+'\n')
print(f'Passed captured Java RDS callback, ownership and synthetic controller checks. {path}')
