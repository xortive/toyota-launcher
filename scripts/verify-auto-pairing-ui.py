#!/usr/bin/env python3
"""Check nonfatal pairing advice over projection and usable climate controls; emulator only."""
import argparse,hashlib,json,re,subprocess
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'));p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
def run(*args):return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
def tree():
 run('shell','rm','-f','/sdcard/crown-auto-advice.xml')
 assert 'dumped to:' in run('shell','uiautomator','dump','/sdcard/crown-auto-advice.xml'),'No fresh hierarchy'
 return ET.fromstring(run('shell','cat','/sdcard/crown-auto-advice.xml'))
def launch(phase,advice):
 run('shell','am','force-stop','dev.crown.headunit')
 run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page','PROJECTION','--es','preview-scenario','ANDROID_AUTO','--es','preview-projection-phase',phase,'--ez','preview-auto-pairing',str(advice).lower(),'--ez','preview-freeze','true')
 return tree()
def tap(label):
 n=next(n for n in tree().iter('node') if n.get('content-desc')==label)
 x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')));run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:');digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
advice='Pair and connect this Android phone in Select phone for Bluetooth calls. Approve pairing on your phone.'
root=launch('CONNECTED',True)
assert any(n.get('text')==advice for n in root.iter('node'))
assert not any('CONNECTING' in (n.get('content-desc') or '') for n in root.iter('node'))
before=next(n.get('content-desc') for n in root.iter('node') if (n.get('content-desc') or '').startswith('Passenger temperature '))
tap('Increase Passenger temperature')
after=next(n.get('content-desc') for n in tree().iter('node') if (n.get('content-desc') or '').startswith('Passenger temperature '))
assert before!=after
root=launch('NEGOTIATING',True)
assert any('CHECK PHONE' in (n.get('content-desc') or '') for n in root.iter('node'))
assert any(advice in (n.get('text') or n.get('content-desc') or '') for n in root.iter('node'))
root=launch('CONNECTED',False)
assert not any(advice in (n.get('text') or n.get('content-desc') or '') for n in root.iter('node'))
run('shell','am','force-stop','dev.crown.headunit')
report={'scope':'Synthetic Android Auto connection/advice UI and climate; no phone pairing or physical call/audio validation','debug_apk_sha256':digest,
 'connected_nonfatal_banner':True,'climate_controls_remain_usable':True,'negotiating_setup_advice':True,'clear_advice_without_failure':True}
path=ROOT/'android/docs/auto-pairing-ui-emulator-results.json';path.write_text(json.dumps(report,indent=2)+'\n')
print(f'Passed Android Auto pairing advice and projection/climate visibility. {path}')
