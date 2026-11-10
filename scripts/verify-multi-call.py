#!/usr/bin/env python3
"""Exercise emulator multi-call UI and synthetic Binder leases; never places a real call."""
import argparse, hashlib, json, re, subprocess, time, uuid
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554')
p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'))
p.add_argument('--install',action='store_true')
a=p.parse_args(); adb=[a.adb,'-s',a.serial]
def run(*args): return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
def tree():
 run('shell','rm','-f','/sdcard/crown-multi.xml')
 output=run('shell','uiautomator','dump','/sdcard/crown-multi.xml')
 assert 'dumped to:' in output,'Hierarchy export failed; refusing stale UI evidence'
 return ET.fromstring(run('shell','cat','/sdcard/crown-multi.xml'))
def node(label):
 for _ in range(4):
  found=next((n for n in tree().iter('node') if n.get('content-desc')==label),None)
  if found is not None: return found
  time.sleep(.2)
 raise AssertionError('Missing control: '+label)
def tap(label):
 n=node(label); assert n.get('enabled')=='true',label
 x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
 run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2)); tree()
def report(request):
 for _ in range(40):
  r=run('shell','run-as','dev.crown.headunit','cat','files/multi-call-probe.json')
  data=json.loads(r)
  if data.get('requestId')==request and 'staleBinderCallbackRejected' in data: return data
  time.sleep(.1)
 raise AssertionError('Popup/Binder probe did not finish')
def popup(scenario):
 request=uuid.uuid4().hex
 run('shell','am','force-stop','dev.crown.headunit')
 run('shell','am','start','-W','-n','dev.crown.headunit/.MultiCallProbeActivity','--es','scenario',scenario,'--es','requestId',request)
 tree(); report(request); return request
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install: run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:')
digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install for the current build'
mode=run('shell','cmd','appops','get','dev.crown.headunit','SYSTEM_ALERT_WINDOW')
match=re.search(r'SYSTEM_ALERT_WINDOW:\s*(allow|ignore|deny|default|foreground)',mode)
original=match.group(1) if match else 'default'
result={'scope':'Emulator/synthetic calls and Binder callbacks; no real phone validation','debug_apk_sha256':digest}
try:
 run('shell','am','force-stop','dev.crown.headunit')
 run('shell','cmd','appops','set','dev.crown.headunit','SYSTEM_ALERT_WINDOW','ignore')
 request=popup('WAITING'); data=report(request)
 assert data['bothCallerNames'] and data['staleBinderCallbackRejected']
 assert not any(n.get('content-desc')=='Answer call' and n.get('enabled')=='true' for n in tree().iter('node'))
 assert not any(n.get('content-desc')=='End or reject call' and n.get('enabled')=='true' for n in tree().iter('node'))
 tap('Answer waiting call'); tap('Mute call microphone'); tap('Switch call audio between phone and car'); tap('Merge calls'); tap('End or reject call')
 data=report(request); assert [c['code'] for c in data['commands']]==[32,42,14,39,10]
 assert data['commands'][2]['arguments']==[2] and all(not c['arguments'] for i,c in enumerate(data['commands']) if i!=2)
 assert not data['active']; result['popup_wait_swap_mute_route_merge_end']=True; result['stale_binder_callback_rejected']=True
 request=popup('HELD'); tap('End current call'); assert report(request)['active'] and report(request)['commands'][0]['code']==34
 request=popup('WAITING'); tap('Reject waiting call'); assert report(request)['active'] and report(request)['commands'][0]['code']==33
 result['separate_hang_paths_preserve_remaining_call']=True
 run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page','BT_PHONE','--es','preview-scenario','WAITING','--ez','preview-freeze','true')
 assert node('Answer waiting').get('enabled')=='true'
 assert node('Merge').get('enabled')=='true'
 tap('Answer waiting'); assert node('Swap').get('enabled')=='true'; tap('Keypad'); assert node('1').get('enabled')=='true'
 assert not any(n.get('content-desc')=='Merge' for n in tree().iter('node'))
 tap('1'); tap('Calls')
 tap('Merge'); assert node('End').get('enabled')=='true'
 result['phone_page_waiting_held_conference_and_keypad']=True
finally:
 try: run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page','HOME','--es','preview-scenario','BLUETOOTH','--ez','preview-freeze','false')
 finally: run('shell','cmd','appops','set','dev.crown.headunit','SYSTEM_ALERT_WINDOW',original)
output=ROOT/'android/docs/multi-call-emulator-results.json'
output.write_text(json.dumps(result,indent=2)+'\n')
print(f'Passed multi-call phone/popup actions, caller names, keypad and stale Binder lease. {output}')
