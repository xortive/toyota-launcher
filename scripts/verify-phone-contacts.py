#!/usr/bin/env python3
"""Exercise contact UI/persistence and owner guards with emulator-only phone fixtures."""
import argparse,hashlib,json,re,subprocess
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'));p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
def run(*args):return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
def tree():
 run('shell','rm','-f','/sdcard/crown-phone-contacts.xml')
 assert 'dumped to:' in run('shell','uiautomator','dump','/sdcard/crown-phone-contacts.xml'),'No fresh hierarchy'
 return ET.fromstring(run('shell','cat','/sdcard/crown-phone-contacts.xml'))
def nodes(label):return [n for n in tree().iter('node') if label.casefold() in [(n.get('text') or '').casefold(),(n.get('content-desc') or '').casefold()]]
def has(label):return bool(nodes(label))
def touch(label,long=False):
 matches=[n for n in nodes(label) if n.get('enabled')=='true']
 buttons=[n for n in matches if n.get('class')=='android.widget.Button' and n.get('clickable')=='true']
 node=(buttons or matches)[0]
 x1,y1,x2,y2=map(int,re.findall(r'\d+',node.get('bounds')));x=str((x1+x2)//2);y=str((y1+y2)//2)
 if long:run('shell','input','swipe',x,y,x,y,'850')
 else:run('shell','input','tap',x,y)
def probe(stage):
 run('shell','am','start','-W','-n','dev.crown.headunit/.PhoneContactProbeActivity','--es','stage',stage)
 return json.loads(run('shell','run-as','dev.crown.headunit','cat','files/phone-contact-probe.json'))
def page(name):
 run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page',name,'--ez','preview-freeze','true')
 tree()
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:');digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
run('shell','am','force-stop','dev.crown.headunit')
checks={}
try:
 probe('reset');page('BT_CONTACTS')
 touch('Alex Morgan',long=True);touch('Add favorite');touch('All contacts')
 assert has('Favorites') and has('★ Alex Morgan')
 touch('★ Alex Morgan',long=True);touch('Assign speed dial');touch('1: Empty')
 assert has('Speed dial 1 · 5550102040')
 checks['favorite_and_slot_assignment_ui']=True
 page('BT_PHONE');touch('1',long=True);touch('Call')
 # Switch phones while the original phone's call confirmation is still visible.
 report=probe('phone-b');assert report['staleDialRejected'] and report['staleEditRejected']
 touch('Call');assert has('Reconnect the selected phone and finish the current call')
 checks['stale_confirmation_rejected']=True
 page('BT_CONTACTS');touch('All contacts');assert has('No favorites')
 assert probe('report')['phoneBSlots']==0
 checks['phone_isolation']=True
 probe('phone-a');page('BT_PHONE');touch('1',long=True);touch('Call');touch('Call')
 assert probe('report')['callActive'];page('BT_PHONE');touch('End')
 checks['speed_dial_calls_captured_phone']=True
 page('BT_RECENTS');touch('All calls');assert has('Workshop') and not has('Jamie Chen')
 touch('Missed');assert has('Jamie Chen') and not has('Workshop')
 touch('Incoming');assert has('Alex Morgan') and not has('Jamie Chen')
 checks['missed_incoming_outgoing_filters']=True
 page('BT_SETTINGS');touch('Contact sync');touch('Each connection')
 tree();report=probe('report');assert report['phoneAPolicy']=='EACH_CONNECTION' and report['syncCompleted'] and not report['syncing']
 report=probe('duplicate-status');assert not report['syncing']
 checks['automatic_policy_ui_once_per_connection']=True
 report=probe('pending-sync-switch');assert report['currentPhoneB'] and not report['syncing']
 tree();report=probe('report');assert not report['syncCompleted'] and not report['syncing']
 checks['pending_sync_canceled_on_phone_swap']=True
 run('shell','am','force-stop','dev.crown.headunit')
 report=probe('phone-a');assert report['phoneAFavorites']==1 and report['phoneASlot1'] and report['phoneAPolicy']=='EACH_CONNECTION'
 checks['persistent_book_and_policy_after_process_restart']=True
finally:
 probe('cleanup');run('shell','am','force-stop','dev.crown.headunit')
output={'scope':'Synthetic contacts/phones and actual emulator UI; no physical PBAP, phone or audible call validation','debug_apk_sha256':digest,'checks':checks}
path=ROOT/'android/docs/phone-contacts-emulator-results.json';path.write_text(json.dumps(output,indent=2)+'\n')
print(f'Passed favorites/speed dial, phone ownership, persistence, history filters and automatic sync. {path}')
