#!/usr/bin/env python3
"""Check CarPlay audio versus playback transitions on an emulator without native phone/audio hardware."""
import argparse,hashlib,json,subprocess,time,uuid
from pathlib import Path
root=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--serial',default='emulator-5554');p.add_argument('--install',action='store_true')
p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'))
a=p.parse_args();base=[a.adb,'-s',a.serial]
def adb(*command):return subprocess.run(base+list(command),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
assert adb('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=root/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:adb('install','--no-streaming','-r',str(apk))
installed=adb('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:')
digest=adb('shell','sha256sum',installed).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
request=uuid.uuid4().hex
adb('shell','am','start','-n','dev.crown.headunit/.CarplayAudioStateProbeActivity','--es','requestId',request)
deadline=time.monotonic()+45
while time.monotonic()<deadline:
    r=subprocess.run(base+['shell','run-as','dev.crown.headunit','cat','files/carplay-audio-state-probe.json'],capture_output=True,text=True,timeout=10)
    try:report=json.loads(r.stdout)
    except json.JSONDecodeError:report={}
    if report.get('requestId')==request:
        assert report.get('success'),report
        for key in ['playbackOnDoesNotEnableMixing','playbackOnCannotHoldStoppedAudioBeyondGrace','playbackOffDoesNotStopNativeAudio','nativeAudioOffReleasesWithRealTimer','readyMetadataOwnershipThroughRealBinderFrames']:assert report.get(key),report
        report['debug_apk_sha256']=digest
        output=root/'android/docs/carplay-audio-state-emulator-results.json'
        output.write_text(json.dumps(report,indent=2)+'\n')
        print(f'CarPlay playback/mixer transition checks passed: {output}');break
    time.sleep(.5)
else:raise AssertionError('No matching state probe report; inspect the live activity before retrying')
