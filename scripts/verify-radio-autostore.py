#!/usr/bin/env python3
"""Verify scan-order UI and synthetic autostore. No native tuner or physical reception claim."""
import argparse,hashlib,json,re,subprocess
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554')
p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'))
p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
def run(*args): return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
def tree():
 run('shell','rm','-f','/sdcard/crown-radio-store.xml')
 output=run('shell','uiautomator','dump','/sdcard/crown-radio-store.xml')
 assert 'dumped to:' in output,'Fresh UI hierarchy unavailable'
 return ET.fromstring(run('shell','cat','/sdcard/crown-radio-store.xml'))
def names(): return {n.get(k,'') for n in tree().iter('node') for k in ['text','content-desc']}
def tap(label):
 n=next(n for n in tree().iter('node') if label in [n.get('text'),n.get('content-desc')])
 x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
 run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));tree()
def page(name): run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page',name,'--es','preview-scenario','BLUETOOTH','--ez','preview-freeze','true')
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:')
digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
page('RADIO_SETTINGS');original='Frequency' if 'Frequency order' in names() else 'Strongest signal'
try:
 tap('AUTOSTORE ORDER');tap('Frequency');page('RADIO_SETTINGS');assert 'Frequency order' in names()
 tap('AUTOSTORE ORDER');tap('Strongest signal');page('RADIO_SETTINGS');assert 'Strongest signal first' in names()
 page('RADIO');tap('Autostore');assert any('Replace compatible FM preset banks?' in n for n in names());tap('Store')
 assert 'Stored 18 FM stations; 0 default slots' in names()
 result={'scope':'Emulator UI/synthetic scan only; no JNI, hardware strength or native cancellation proof','debug_apk_sha256':digest,
         'scan_order_persists':True,'family_confirmation':True,'synthetic_eighteen_fm_slots':True}
finally:
 page('RADIO_SETTINGS');tap('AUTOSTORE ORDER');tap(original)
 run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page','HOME','--es','preview-scenario','BLUETOOTH','--ez','preview-freeze','false')
output=ROOT/'android/docs/radio-autostore-emulator-results.json';output.write_text(json.dumps(result,indent=2)+'\n')
print(f'Passed scan-order persistence, compatible-bank confirmation and synthetic autostore UI. {output}')
