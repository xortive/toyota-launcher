#!/usr/bin/env python3
"""Check actual climate views against synthetic feedback; never emits CAN commands."""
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
 run('shell','rm','-f','/sdcard/crown-airflow.xml')
 assert 'dumped to:' in run('shell','uiautomator','dump','/sdcard/crown-airflow.xml'),'Fresh UI hierarchy missing'
 return ET.fromstring(run('shell','cat','/sdcard/crown-airflow.xml'))
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:')
digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
run('shell','am','force-stop','dev.crown.headunit')
run('shell','am','start','-W','-n','dev.crown.headunit/.AirflowProbeActivity')
output={'scope':'Actual emulator climate strip/popup with synthetic feedback; no CAN execution','debug_apk_sha256':digest,'stages':[]}
for stage,confirmed in enumerate(['FACE','FACE_FEET','FEET','FEET_WINDSHIELD']):
 root=tree();report=json.loads(run('shell','run-as','dev.crown.headunit','cat','files/airflow-probe.json'))
 assert report['stage']==stage and report['confirmed']==confirmed
 selected=[n.get('content-desc') for n in root.iter('node') if n.get('selected')=='true' and n.get('content-desc','').startswith('Airflow ')]
 assert selected.count('Airflow '+confirmed.lower().replace('_',' '))==2,selected
 pending=[n for n in root.iter('node') if 'requested; changing' in n.get('content-desc','')]
 assert len(pending)==(2 if stage<3 else 0)
 assert all(n.get('selected')=='false' for n in pending)
 output['stages'].append({'confirmed':confirmed,'changing':report['changing'],'both_views_confirmed':True,'request_distinct':True})
 if stage<3:
  n=next(n for n in root.iter('node') if n.get('content-desc')=='Next airflow feedback')
  x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
  run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))
path=ROOT/'android/docs/airflow-feedback-emulator-results.json';path.write_text(json.dumps(output,indent=2)+'\n')
print(f'Passed four confirmed airflow stages and distinct requested markers in both climate views. {path}')
