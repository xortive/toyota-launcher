#!/usr/bin/env python3
"""Validate volume UI with synthetic ranges; never submits actual Toolkit/audio commands."""
import argparse,hashlib,json,re,subprocess
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'));p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
def run(*args):return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
def tree():
 run('shell','rm','-f','/sdcard/crown-volume.xml')
 assert 'dumped to:' in run('shell','uiautomator','dump','/sdcard/crown-volume.xml'),'No fresh hierarchy'
 return ET.fromstring(run('shell','cat','/sdcard/crown-volume.xml'))
def tap(label):
 n=next(n for n in tree().iter('node') if n.get('content-desc')==label)
 x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')));run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2));tree()
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:');digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
output={'scope':'Synthetic volume UI/model; no physical knob/audio writes or live maximum discovery','debug_apk_sha256':digest,'known_ranges':[]}
for maximum in [31,36,40,0]:
 run('shell','am','force-stop','dev.crown.headunit')
 run('shell','am','start','-W','-n','dev.crown.headunit/.VolumeCapabilityProbeActivity','--ei','maximum',str(maximum),'--ei','volume',str(maximum or 37))
 root=tree();desc={n.get('content-desc') for n in root.iter('node')}
 assert ('Volume range 0 to '+str(maximum) if maximum else 'Volume range not reported') in desc
 if maximum:
  assert 'Raise volume' not in desc;tap('Lower volume');tap('Raise volume');output['known_ranges'].append(maximum)
 else:
  assert '37' in desc;tap('Raise volume');tap('Lower volume');output['unknown_maximum_37_usable']=True
 report=json.loads(run('shell','run-as','dev.crown.headunit','cat','files/volume-capability-probe.json'))
 assert all(c['code']==0 and c['arguments'] in [[-1],[-2]] for c in report['commands'])
output['relative_commands_only']=True
path=ROOT/'android/docs/volume-capability-emulator-results.json';path.write_text(json.dumps(output,indent=2)+'\n')
print(f'Passed 31/36/40 volume boundaries and usable unknown-range 37 with relative commands. {path}')
