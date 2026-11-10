#!/usr/bin/env python3
"""Verify power feedback/guards in the real settings UI using emulator-only fixtures."""
import argparse,hashlib,json,re,subprocess,time
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'));p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
def run(*args):return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
def tree():
 run('shell','rm','-f','/sdcard/crown-bt-power.xml')
 assert 'dumped to:' in run('shell','uiautomator','dump','/sdcard/crown-bt-power.xml'),'No fresh hierarchy'
 return ET.fromstring(run('shell','cat','/sdcard/crown-bt-power.xml'))
def matches(n,label):return label.casefold() in [(n.get('text') or '').casefold(),(n.get('content-desc') or '').casefold()]
def row(root,label):return next(n for n in root.iter('node') if n.get('class')=='android.widget.LinearLayout' and n.get('clickable')=='true' and any(matches(c,label) for c in n.iter('node')))
def has(root,label):return any(matches(n,label) for n in root.iter('node'))
def tap(label):
 candidates=[n for n in tree().iter('node') if matches(n,label)]
 buttons=[n for n in candidates if n.get('class')=='android.widget.Button']
 n=(buttons or candidates)[0]; x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
 run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))
def probe(stage):run('shell','am','start','-W','-n','dev.crown.headunit/.PhoneContactProbeActivity','--es','stage',stage)
def page():
 run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page','BT_SETTINGS','--ez','preview-freeze','true')
 return tree()
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:');digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
run('shell','am','force-stop','dev.crown.headunit');checks={}
try:
 probe('power-on');root=page();assert has(root,'On') and row(root,'Bluetooth power').get('enabled')=='true'
 tap('Bluetooth power');tap('Turn off');assert has(tree(),'Off')
 tap('Bluetooth power');tap('Turn on');assert has(tree(),'On')
 checks['confirmed_on_off_controls']=True
 probe('power-on');page();tap('Bluetooth power');probe('power-unknown');tap('Turn off')
 assert has(tree(),'Power state changed or Bluetooth is in use; select it again')
 checks['stale_confirmation_rejected']=True
 for stage,label in [('power-unknown','Not reported'),('power-call','On · Call in progress'),('power-projection','On · Phone projection in use')]:
  probe(stage);root=page();assert has(root,label) and row(root,'Bluetooth power').get('enabled')=='false'
 checks['unknown_call_projection_guards']=True
 probe('power-on');page();probe('power-no-echo');tap('Bluetooth power');tap('Turn off')
 root=tree();assert has(root,'On · Turning off…') and row(root,'Bluetooth power').get('enabled')=='false'
 deadline=time.monotonic()+12
 while time.monotonic()<deadline:
  root=tree()
  if has(root,'On · No confirmation'):break
 else:raise AssertionError('Power timeout not shown')
 checks['pending_and_timeout_preserve_confirmed_power']=True
 page()
 for _ in range(4):run('shell','input','swipe','900','560','900','190','400')
 root=tree();assert has(root,'Factory Bluetooth') and has(root,'Not installed') and row(root,'Factory Bluetooth').get('enabled')=='false'
 checks['absent_factory_app_reported']=True
finally:
 probe('cleanup');run('shell','am','force-stop','dev.crown.headunit')
output={'scope':'Synthetic module feedback, call/projection state and actual emulator UI; no physical Bluetooth power/audio or OEM app validation','debug_apk_sha256':digest,'checks':checks}
path=ROOT/'android/docs/bluetooth-power-emulator-results.json';path.write_text(json.dumps(output,indent=2)+'\n')
print(f'Passed Bluetooth power confirmation, timeout, ownership/usage guards and OEM availability. {path}')
