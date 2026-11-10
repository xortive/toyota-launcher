#!/usr/bin/env python3
"""Exercise real controller scheduling with a synthetic tuner and the emulator Retry UI."""
import argparse,hashlib,json,re,subprocess,time
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'));p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
def run(*args):return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
def tree():
 run('shell','rm','-f','/sdcard/crown-radio-recovery.xml')
 assert 'dumped to:' in run('shell','uiautomator','dump','/sdcard/crown-radio-recovery.xml'),'No fresh hierarchy'
 return ET.fromstring(run('shell','cat','/sdcard/crown-radio-recovery.xml'))
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:');digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
run('shell','am','force-stop','dev.crown.headunit');run('shell','run-as','dev.crown.headunit','rm','-f','files/radio-recovery-probe.json')
run('shell','am','start','-W','-n','dev.crown.headunit/.RadioRecoveryProbeActivity')
deadline=time.monotonic()+25
while time.monotonic()<deadline:
 result=subprocess.run(adb+['shell','run-as','dev.crown.headunit','cat','files/radio-recovery-probe.json'],capture_output=True,text=True,timeout=10)
 if result.returncode==0:
  report=json.loads(result.stdout);break
 time.sleep(.25)
else:raise AssertionError('No fresh controller report')
assert report.get('success'),report
for key in ['openFailureVisibleAndNoModuleFallback','boundedOpenRecoveryRestoresRememberedTune','mandatoryQueryRetiresReadiness','sourceExitCancelsPendingReopen','lateOldSourceQueryCannotRetireReplacement','failedTuneRetiresReadiness','closedControllerCannotRecoverOrPublish']:assert report.get(key),key
def launch(scenario):
 run('shell','am','force-stop','dev.crown.headunit')
 run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page','RADIO','--es','preview-scenario',scenario,'--ez','preview-radio-failure','true','--ez','preview-freeze','true')
 return tree()
def node(root,label):return next(n for n in root.iter('node') if n.get('content-desc')==label)
root=launch('BLUETOOTH')
assert node(root,'Retry').get('enabled')=='true'
assert not any(n.get('content-desc')=='Tune +' for n in root.iter('node'))
assert any('Radio open unavailable' in (n.get('content-desc') or '') for n in root.iter('node'))
x1,y1,x2,y2=map(int,re.findall(r'\d+',node(root,'Retry').get('bounds')))
run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))
root=tree();assert not any(n.get('content-desc')=='Retry' for n in root.iter('node'))
assert node(root,'Tune +').get('enabled')=='true'
root=launch('CALL');assert not any(n.get('content-desc')=='Retry' for n in root.iter('node'))
report['retryUiAndStaleControls']=True;report['retryBlockedDuringCall']=True;report['debug_apk_sha256']=digest
run('shell','am','force-stop','dev.crown.headunit')
path=ROOT/'android/docs/radio-recovery-emulator-results.json';path.write_text(json.dumps(report,indent=2)+'\n')
print(f'Passed synthetic tuner controller recovery and Retry UI. {path}')
