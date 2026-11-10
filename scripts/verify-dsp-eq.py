#!/usr/bin/env python3
"""Verify synthetic DSP repository/Binder behavior and actual EQ editing UI; emulator only."""
import argparse,hashlib,json,re,subprocess,time
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--save-only',action='store_true',help='Verify native save eligibility and autosave semantics')
p.add_argument('--nor-only',action='store_true',help='Verify profile-15 NOR/TDM shared EQ UI')
p.add_argument('--c7739-only',action='store_true',help='Verify C7739/profile-16 EQ UI')
p.add_argument('--du-new-only',action='store_true',help='Verify DU561NEW/NEW2 Q-only EQ, save and reset UI')
p.add_argument('--fc-only',action='store_true',help='Verify C7738FC EQ editing/save/reset UI')
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'));p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
recent_taps=[]
def run(*args):return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
def tree():
 for _ in range(3):
  run('shell','rm','-f','/sdcard/crown-dsp-eq.xml')
  observed=run('shell','uiautomator','dump','/sdcard/crown-dsp-eq.xml')
  if 'dumped to:' in observed:return ET.fromstring(run('shell','cat','/sdcard/crown-dsp-eq.xml'))
 raise AssertionError('No fresh hierarchy after three observations: '+observed)
def names(root=None):return {n.get(k,'') for n in (root if root is not None else tree()).iter('node') for k in ('text','content-desc')}
def find(label):
 for _ in range(12):
  root=tree();n=next((n for n in root.iter('node') if label in (n.get('text'),n.get('content-desc'))),None)
  if n is not None:return n
  run('shell','input','swipe','1100','590','1100','230','350')
 raise AssertionError(f'No visible {label}')
def tap(label):
 n=find(label)
 x1,y1,x2,y2=map(int,re.findall(r'-?\d+',n.get('bounds')))
 assert x2>x1 and y2>y1 and 0<=x1<x2<=1280 and 0<=y1<y2<=720,(label,n.attrib)
 recent_taps.append((label,n.get('bounds')));del recent_taps[:-8]
 run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))
def launch():run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page','EQUALIZER','--ez','preview-freeze','true')
def band(hz):tap('Band details');tap(f'Band 1 · {hz} Hz')
def input_q(value):
 n=None
 for _ in range(3):
  root=tree();n=next((n for n in root.iter('node') if n.get('class')=='android.widget.EditText'),None)
  if n is not None:break
 assert n is not None,('Q editor did not appear',recent_taps,names(root))
 x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')));run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))
 run('shell','input','keyevent','KEYCODE_MOVE_END');run('shell','input','keyevent',*(['67']*12));run('shell','input','text',value)
 assert next(n for n in tree().iter('node') if n.get('class')=='android.widget.EditText').get('text')==value
 run('shell','input','keyevent','4');tap('Set')
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:');digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
run('shell','am','force-stop','dev.crown.headunit');run('shell','run-as','dev.crown.headunit','rm','-f','files/dsp-eq-probe.json')
run('shell','am','start','-n','dev.crown.headunit/.DspEqProbeActivity')
deadline=time.monotonic()+20
while time.monotonic()<deadline:
 result=subprocess.run(adb+['shell','run-as','dev.crown.headunit','cat','files/dsp-eq-probe.json'],capture_output=True,text=True,timeout=10)
 if result.returncode==0:report=json.loads(result.stdout);break
 time.sleep(.25)
else:raise AssertionError('No fresh DSP report')
assert report.get('success'),report
for key in ['savedPresetRecallsFrequencyGainAndQ','flattenPreservesParametersAndCustomAutosave','fullResetErasesSavedEq','multiCustomRequiresConfirmedCapability','changedChipRetiresParametersAndControls','du561AndC7738ParameterEditingAndStorageGates','profileReplayUsesRegisteredStateAndFreshCallbacks','exactDspCommandParcelFraming','retiredModuleCannotReplayOldParameters','c7738FcParameterSaveRecallAndResetDefaults','newDu561AppliedQStorageAndFrequencyRejected','c7739EditsSaveRecallAndOwnDefaults','norTdmSharedEqSaveResetDefaults','multiSaveRequiresChangesAndCustomEditsAutosave']:assert report.get(key),key
print('Repository and Binder checks passed.',flush=True)
if not a.fc_only and not a.du_new_only and not a.c7739_only and not a.nor_only and not a.save_only:
 run('shell','am','force-stop','dev.crown.headunit');launch()
 assert {'Band details','Reset EQ','Flatten EQ gains; keep frequency and Q'}<=names()
 tap('Preset');tap('Standard')
 band(63);tap('Center frequency · 63 Hz');tap('20 Hz')
 band(20);tap('Q · 4.0');input_q('0.75');assert 'Enter 0.7–8.0 in steps of 0.1' in names();input_q('0.7')
 band(20);assert 'Q · 0.7' in names();launch()
 tap('Save EQ');tap('Custom 2');assert any('Replace Custom 2' in n for n in names());tap('Save EQ')
 tap('Preset');assert find('Custom 2').get('selected')=='true'
 launch();tap('Preset');tap('Standard');tap('Preset');tap('Custom 2');band(20);assert 'Q · 0.7' in names();launch()
 tap('Flatten EQ gains; keep frequency and Q');band(20);assert 'Q · 0.7' in names();launch()
 print('Editing, saved recall and Flatten UI passed.',flush=True)
 tap('Reset EQ');assert any('erase saved custom EQ presets' in n for n in names());tap('Reset EQ')
 band(63);assert 'Q · 4.0' in names();launch()
 tap('Preset');tap('Custom 2');band(63);assert 'Q · 4.0' in names();launch()
 tap('Reset EQ');run('shell','am','start','-n','dev.crown.headunit/.DspEqProbeActivity','--es','stage','chip7');tap('Reset EQ')
 assert 'DSP changed; select the setting again' in names();tap('Cancel')
 assert not {'Band details','Save EQ','Reset EQ'} & names()
 run('shell','am','force-stop','dev.crown.headunit');launch()
 run('shell','am','start','-n','dev.crown.headunit/.DspEqProbeActivity','--es','stage','single');tap('Save EQ')
 assert 'Custom' in names();assert 'Custom 2' not in names()
 report.update({'frequencyAndQEditorUi':True,'invalidQRejectedWithoutRounding':True,'saveAndRecallUi':True,'flattenKeepsQAndFrequencyUi':True,'fullResetConfirmationAndErasureUi':True,'staleResetAndOtherChipHiddenUi':True,'singleCustomCapabilityUi':True,'debug_apk_sha256':digest})
for chip in (() if a.save_only else (15,) if a.nor_only else (16,) if a.c7739_only else (17,18) if a.du_new_only else (14,) if a.fc_only else (12,13,14,15,16,17,18)):
 run('shell','am','force-stop','dev.crown.headunit');launch()
 run('shell','run-as','dev.crown.headunit','rm','-f','files/dsp-eq-stage.txt')
 run('shell','am','start','-n','dev.crown.headunit/.DspEqProbeActivity','--es','stage',f'chip{chip}')
 deadline=time.monotonic()+20
 while time.monotonic()<deadline:
  staged=subprocess.run(adb+['shell','run-as','dev.crown.headunit','cat','files/dsp-eq-stage.txt'],capture_output=True,text=True,timeout=10)
  if staged.returncode==0 and staged.stdout==f'chip{chip}':break
  time.sleep(.25)
 else:raise AssertionError('EQ profile stage did not finish')
 assert {'Band details','Reset EQ'}<=names()
 if chip in (17,18):
  hz=20;band(hz);assert not any(n.startswith('Center frequency') for n in names())
 else:
  hz=24;band(63);tap('Center frequency · 63 Hz');tap('24 Hz');band(hz)
 tap('Q · '+('5.0' if chip==14 else '4.7' if chip==16 else '3.2' if chip==15 else '4.0'));input_q('0.7')
 band(hz);assert 'Q · 0.7' in names()
 launch();tap('Save EQ');tap('Custom 2');tap('Save EQ')
 tap('Preset');assert find('Custom 2').get('selected')=='true'
 launch();tap('Preset');tap('Standard');tap('Preset');tap('Custom 2')
 band(hz);assert 'Q · 0.7' in names()
 launch();tap('Reset EQ');tap('Reset EQ')
 tap('Preset');tap('Custom 2');band(20);assert ('Q · '+('5.0' if chip==14 else '4.7' if chip==16 else '3.2' if chip==15 else '4.0')) in names()
 report[f'chip{chip}QOnlyAndFrequencyHiddenUi' if chip in (17,18) else f'chip{chip}FrequencyAndQEditorUi']=True
 report[f'chip{chip}SaveRecallAndEqResetUi']=True
if a.save_only:
 def stage_snapshot(name):
  run('shell','run-as','dev.crown.headunit','rm','-f','files/dsp-eq-stage.txt')
  run('shell','am','start','-n','dev.crown.headunit/.DspEqProbeActivity','--es','stage',name)
  deadline=time.monotonic()+20
  while time.monotonic()<deadline:
   staged=subprocess.run(adb+['shell','run-as','dev.crown.headunit','cat','files/dsp-eq-stage.txt'],capture_output=True,text=True,timeout=10)
   if staged.returncode==0 and staged.stdout==name:return
   time.sleep(.25)
  raise AssertionError('Save scenario stage did not finish')
 run('shell','am','force-stop','dev.crown.headunit');launch();assert 'Save EQ' not in names()
 tap('Preset');tap('Standard');band(63);tap('Q · 4.0');input_q('0.7');launch();assert 'Save EQ' in names()
 tap('Save EQ');tap('Custom 2');tap('Save EQ');assert 'Save EQ' not in names()
 band(63);tap('Q · 0.7');input_q('0.8');launch();assert 'Save EQ' not in names()
 tap('Preset');tap('Standard');tap('Preset');tap('Custom 2');band(63);assert 'Q · 0.8' in names()
 launch();tap('Preset');tap('Standard');band(63);tap('Q · 4.0');input_q('0.9');launch()
 tap('Save EQ');tap('Custom 3');stage_snapshot('saveClean');tap('Save EQ')
 assert 'Saved preset unavailable' in names();tap('Cancel');launch()
 stage_snapshot('singleStd');launch();band(63);tap('Q · 4.0');input_q('0.7');launch()
 tap('Preset');assert find('Custom').get('selected')=='true';launch();assert 'Save EQ' in names()
 tap('Save EQ');assert 'Custom 2' not in names();tap('Custom');tap('Save EQ')
 report['saveEligibilityCustomAutosaveStaleConfirmationAndSingleModeUi']=True
 print('Native save eligibility and autosave UI passed.',flush=True)
run('shell','am','force-stop','dev.crown.headunit')
report['debug_apk_sha256']=digest
report['c7738FcOnlyUi']=a.fc_only
report['newDu561OnlyUi']=a.du_new_only
report['c7739OnlyUi']=a.c7739_only
report['norOnlyUi']=a.nor_only
report['saveOnlyUi']=a.save_only
path=ROOT/('android/docs/dsp-eq-save-emulator-results.json' if a.save_only else 'android/docs/dsp-eq-nor-emulator-results.json' if a.nor_only else 'android/docs/dsp-eq-c7739-emulator-results.json' if a.c7739_only else 'android/docs/dsp-eq-du-new-emulator-results.json' if a.du_new_only else 'android/docs/dsp-eq-fc-emulator-results.json' if a.fc_only else 'android/docs/dsp-eq-emulator-results.json');path.write_text(json.dumps(report,indent=2)+'\n')
print(f'Passed DSP EQ editing, capability, reset and saved-preset UI. {path}')
