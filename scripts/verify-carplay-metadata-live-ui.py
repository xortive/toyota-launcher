#!/usr/bin/env python3
"""Native-format metadata Binder frames -> live service -> actual Now Playing views, emulator only."""
import argparse,hashlib,json,subprocess,time,uuid
from pathlib import Path
import xml.etree.ElementTree as E
root=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--install',action='store_true')
p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'))
a=p.parse_args();base=[a.adb,'-s',a.serial]
def adb(*args):return subprocess.run(base+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
assert adb('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=root/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:adb('install','--no-streaming','-r',str(apk))
installed=adb('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:')
digest=adb('shell','sha256sum',installed).split()[0];assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
adb('shell','am','force-stop','dev.crown.headunit')
adb('shell','am','start','-n','dev.crown.headunit/.MainActivity','--es','preview-page','NOW_PLAYING','--es','preview-scenario','CARPLAY','--es','preview-language','en','--ez','preview-freeze','true','--ez','preview-live-now-playing','true')
def names():
    for _ in range(3):
        adb('shell','rm','-f','/sdcard/crown-live-metadata.xml')
        result=adb('shell','uiautomator','dump','/sdcard/crown-live-metadata.xml')
        if 'dumped to:' in result:
            tree=E.fromstring(adb('shell','cat','/sdcard/crown-live-metadata.xml'))
            return {value for node in tree.iter('node') for value in [node.get('text'),node.get('content-desc')] if value}
    raise AssertionError('No fresh metadata UI observation')
def expect(*values):
    for _ in range(3):
        current=names()
        if all(value in current for value in values):return
    raise AssertionError({'missing':[v for v in values if v not in current],'observed':sorted(current)})
def stage(value):
    request=uuid.uuid4().hex
    adb('shell','am','start','-n','dev.crown.headunit/.CarplayMetadataProbeActivity','--es','stage',value,'--es','requestId',request)
    deadline=time.monotonic()+20
    while time.monotonic()<deadline:
        r=subprocess.run(base+['shell','run-as','dev.crown.headunit','cat','files/carplay-metadata-stage.txt'],capture_output=True,text=True,timeout=10)
        if r.returncode==0 and r.stdout==request:return
        time.sleep(.25)
    raise AssertionError('Metadata stage did not complete: '+value)
expect('Title No track information')
stage('track');expect('Title Native frame track','Artist Native frame artist','Album Native frame album','1:05 / 3:00','Pause')
stage('partial');expect('Title Updated native track','Artist Native frame artist','Album Native frame album','Play')
stage('clear');expect('Title No track information','Artist —','Album —','Play')
report={'success':True,'scope':'Synthetic native-format Binder frames parsed by production listener, delivered on live service worker via a debug-only reflection fixture, and rendered by actual Now Playing observers; no iPhone/native delivery, artwork file or receiver-epoch acceptance claimed','debug_apk_sha256':digest,'fullMetadataRendered':True,'partialUpdatePreservesOtherFields':True,'playbackUpdatesButton':True,'clearRetiresDisplayedMetadata':True,'cannedPreviewBypassed':True}
output=root/'android/docs/carplay-metadata-live-ui-emulator-results.json';output.write_text(json.dumps(report,indent=2)+'\n')
adb('shell','am','force-stop','dev.crown.headunit')
adb('shell','am','start','-n','dev.crown.headunit/.MainActivity','--es','preview-page','HOME','--ez','preview-freeze','false')
print(f'Live-service metadata UI checks passed: {output}')
