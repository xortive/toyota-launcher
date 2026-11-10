#!/usr/bin/env python3
"""Emulator-only Handler/Toolkit dismissal checks; no OEM service or physical audio writes."""
import argparse,hashlib,json,subprocess,time,uuid
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'));p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
def run(*args):return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=35).stdout.strip()
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:')
digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install for the current debug APK'
run('shell','am','force-stop','dev.crown.headunit')
request=str(uuid.uuid4());run('shell','am','start','-n','dev.crown.headunit/.VolumeDismissalProbeActivity','--es','requestId',request)
report=None
for _ in range(30):
 try:
  candidate=json.loads(run('shell','run-as','dev.crown.headunit','cat','files/volume-dismissal-probe.json'))
  if candidate.get('requestId')==request:report=candidate;break
 except (subprocess.CalledProcessError,json.JSONDecodeError):pass
 time.sleep(.25)
assert report is not None,'Fresh probe report timed out'
assert report.get('success'),report
for key in ['boundedUiOnlyDismissals','queuedCommandRetiredOnDisable','noRetryAfterStockDismissal']:assert report.get(key),report
report['debug_apk_sha256']=digest
path=ROOT/'android/docs/volume-dismissal-emulator-results.json';path.write_text(json.dumps(report,indent=2)+'\n')
print(f'Passed bounded UI dismissals, queued-command retirement and stop after OEM dismissal. {path}')
