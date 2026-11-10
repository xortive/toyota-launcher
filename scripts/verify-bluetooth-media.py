#!/usr/bin/env python3
"""Check the actual BT page with synthetic callbacks; no native phone/audio commands."""
import argparse,hashlib,io,json,re,subprocess
from pathlib import Path
import xml.etree.ElementTree as ET
from PIL import Image
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'));p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
def run(*args):return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
def tree():
 run('shell','rm','-f','/sdcard/crown-bt-media.xml')
 assert 'dumped to:' in run('shell','uiautomator','dump','/sdcard/crown-bt-media.xml'),'No fresh hierarchy'
 return ET.fromstring(run('shell','cat','/sdcard/crown-bt-media.xml'))
def stage(value):
 run('shell','am','start','-W','--activity-single-top','-n','dev.crown.headunit/.BluetoothMediaProbeActivity','--es','stage',value)
 root=tree();return root,{n.get('content-desc') for n in root.iter('node')}
def artwork_color(root):
 node=next(n for n in root.iter('node') if n.get('content-desc')=='Bluetooth album artwork')
 x1,y1,x2,y2=map(int,re.findall(r'\d+',node.get('bounds')))
 data=subprocess.run(adb+['exec-out','screencap','-p'],check=True,capture_output=True,timeout=30).stdout
 return Image.open(io.BytesIO(data)).convert('RGB').getpixel(((x1+x2)//2,(y1+y2)//2))
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:');digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
run('shell','am','force-stop','dev.crown.headunit')
root,desc=stage('rich')
assert '1:23 / 4:05 · aptX HD · Voice assistant active' in desc
assert 'Bluetooth track progress' in desc
assert artwork_color(root)==(255,0,0)
root,desc=stage('samepath');assert artwork_color(root)==(0,0,255)
root,desc=stage('track')
assert 'Title Next synthetic track' in desc
assert 'Bluetooth track progress' not in desc and 'Bluetooth album artwork' not in desc
root,desc=stage('invalid')
assert not any('Voice assistant active' in (s or '') for s in desc)
assert 'Bluetooth album artwork' not in desc and 'Bluetooth track progress' not in desc
root,desc=stage('oversize');assert 'Bluetooth album artwork' not in desc
root,desc=stage('unknowncodec');assert 'Codec 9' in desc
root,desc=stage('disconnected')
assert 'Title —' in desc and 'Bluetooth album artwork' not in desc and 'Bluetooth track progress' not in desc
assert not any(n.get('enabled')=='true' and n.get('content-desc') in ['Previous track','Next track','Play','Pause'] for n in root.iter('node'))
# Check the projection page after exercising the shared loader's close/cancel path.
run('shell','am','force-stop','dev.crown.headunit')
run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page','NOW_PLAYING','--es','preview-scenario','CARPLAY','--ez','preview-freeze','true')
desc={n.get('content-desc') for n in tree().iter('node')}
assert any((s or '').startswith('Title ') and s!='Title —' for s in desc)
assert 'Bluetooth album artwork' not in desc
run('shell','am','force-stop','dev.crown.headunit')
output={'scope':'Synthetic Bluetooth callbacks and actual emulator page; no physical BT/phone/audio validation',
 'debug_apk_sha256':digest,'milliseconds_display':True,'progress_display':True,'codec_and_assistant_feedback':True,
 'local_bitmap_rendered':True,'same_path_bitmap_refreshed':True,'new_track_clears_timing_and_cover':True,
 'invalid_feedback_fallback':True,'oversize_image_rejected':True,'unknown_codec_numeric':True,
 'disconnect_and_late_metadata_retired':True,'projection_page_after_loader_close':True}
path=ROOT/'android/docs/bluetooth-media-emulator-results.json';path.write_text(json.dumps(output,indent=2)+'\n')
print(f'Passed BT timing/artwork/codec/assistant and retirement/fallback checks. {path}')
