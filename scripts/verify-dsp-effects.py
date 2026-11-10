#!/usr/bin/env python3
"""Exercise synthetic DSP effects and actual settings UI; never claims acoustic/headunit acceptance."""
import argparse,hashlib,json,re,subprocess,time
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--timing-only',action='store_true',help='Verify C7738 surround/timing UI')
p.add_argument('--subwoofer-only',action='store_true',help='Verify portable subwoofer cutoffs and amp controls')
p.add_argument('--spatial-only',action='store_true',help='Verify DU561 stereo/spatial UI and profile gates')
p.add_argument('--bass-only',action='store_true',help='Verify DU561/C7738 bass UI')
p.add_argument('--profiles-only',action='store_true',help='Verify new DU561/C7738 filter UI without repeating the existing C7604 UI sequence')
p.add_argument('--serial',default='emulator-5554');p.add_argument('--adb',default=str(Path.home()/'Library/Android/sdk/platform-tools/adb'));p.add_argument('--install',action='store_true')
a=p.parse_args();adb=[a.adb,'-s',a.serial]
def run(*args):return subprocess.run(adb+list(args),check=True,capture_output=True,text=True,timeout=45).stdout.strip()
def tree():
 for _ in range(3):
  run('shell','rm','-f','/sdcard/crown-dsp-effects.xml')
  observation=run('shell','uiautomator','dump','/sdcard/crown-dsp-effects.xml')
  if 'dumped to:' in observation:return ET.fromstring(run('shell','cat','/sdcard/crown-dsp-effects.xml'))
 raise AssertionError('No fresh hierarchy after three observations: '+observation)
def matches(n,label):return any((n.get(k) or '').casefold()==label.casefold() for k in ('text','content-desc'))
recent_taps=[]
scroll_failures=[]
def bounds(n):return tuple(map(int,re.findall(r'-?\d+',n.get('bounds') or '')))
def on_content(n):
 b=bounds(n)
 return len(b)==4 and 0<=b[0]<b[2]<=1280 and 100<=b[1]<b[3]<=684
def scan(predicate):
 for _ in range(40):
  root=tree();n=next((n for n in root.iter('node') if predicate(n) and on_content(n)),None)
  if n is not None:return n
  try:run('shell','input','swipe','1100','560','1100','400','800')
  except subprocess.CalledProcessError as failure:
   scroll_failures.append((failure.stderr or str(failure))[-500:])
   # Observe the live screen again before any subsequent navigation attempt.
   continue
 raise AssertionError(('Control not found',recent_taps[-8:],[(n.get('text') or n.get('content-desc')) for n in root.iter('node') if n.get('text') or n.get('content-desc')]))
def click(n):
 x1,y1,x2,y2=bounds(n);assert on_content(n),n.attrib
 recent_taps.append((n.get('text') or n.get('content-desc'),bounds(n)))
 run('shell','input','tap',str((x1+x2)//2),str((y1+y2)//2))
def tap(label):click(scan(lambda n:matches(n,label)))
def row(label):
 return scan(lambda n:n.get('class')=='android.widget.LinearLayout' and any(c.get('class')=='android.widget.LinearLayout' and any(matches(t,label) for t in list(c)) for c in list(n)))
def value(label):
 r=row(label);return next(n.get('content-desc') for n in list(r) if n.get('class')=='android.view.View')
def visible(r,label):return any(matches(n,label) for n in r.iter('node'))
def page(name='DSP_SETTINGS'):
 run('shell','am','start','-W','-n','dev.crown.headunit/.MainActivity','--es','preview-page',name,'--es','preview-language','en','--ez','preview-freeze','true')
 expected={'DSP_SETTINGS':'DSP controls','SOURCE_LEVELS':'Source levels','SUBWOOFER':'Audio'}[name]
 for _ in range(3):
  root=tree()
  if any(matches(n,expected) and len(bounds(n))==4 and bounds(n)[3]<=100 for n in root.iter('node')):return
 raise AssertionError(('Wrong page after launch',name,recent_taps[-8:]))
def stage(name):
 if name in ('chip12','chip13','typeUnknown','typeChip7','bass12','bass13','bassOverflow','spatialUnknown','sub12','sub13','subUnknown','ampOther','timing13','timingOff'):run('shell','run-as','dev.crown.headunit','rm','-f','files/dsp-effects-stage.txt')
 run('shell','am','start','-n','dev.crown.headunit/.DspEffectsProbeActivity','--es','stage',name)
 if name in ('chip12','chip13','typeUnknown','typeChip7','bass12','bass13','bassOverflow','spatialUnknown','sub12','sub13','subUnknown','ampOther','timing13','timingOff'):
  deadline=time.monotonic()+20
  while time.monotonic()<deadline:
   result=subprocess.run(adb+['shell','run-as','dev.crown.headunit','cat','files/dsp-effects-stage.txt'],capture_output=True,text=True,timeout=10)
   if result.returncode==0 and result.stdout==name:return
   time.sleep(.25)
  raise AssertionError(('Profile stage did not complete',name))
assert run('shell','getprop','ro.kernel.qemu')=='1','Emulator only'
apk=ROOT/'android/app/build/outputs/apk/debug/app-debug.apk'
if a.install:run('install','--no-streaming','-r',str(apk))
path=run('shell','pm','path','dev.crown.headunit').splitlines()[0].removeprefix('package:');digest=run('shell','sha256sum',path).split()[0]
assert digest==hashlib.sha256(apk.read_bytes()).hexdigest(),'Use --install'
run('shell','am','force-stop','dev.crown.headunit');run('shell','run-as','dev.crown.headunit','rm','-f','files/dsp-effects-probe.json')
run('shell','am','start','-n','dev.crown.headunit/.DspEffectsProbeActivity')
deadline=time.monotonic()+120
while time.monotonic()<deadline:
 result=subprocess.run(adb+['shell','run-as','dev.crown.headunit','cat','files/dsp-effects-probe.json'],capture_output=True,text=True,timeout=10)
 if result.returncode==0:report=json.loads(result.stdout);break
 time.sleep(.25)
else:raise AssertionError('No fresh DSP effects report')
assert report.get('success'),report
for key in ['filterUnitsAndBassIndexBounds','independentEnablesAndNoopExcluded','groupDefaultsPreserveSavedEq','malformedFieldRetiresControlAndWholeReset','exactEffectAndDelayParcelFraming','queuedDelayRejectedAfterDisableFeedback','sourceTrimUsesCoefficientLimitWithoutLosingReport','du561C7738FiltersAndResetPreserveSavedEq','filterTypeSelectionsAndDefaultsPreserveCutoffsAndSavedEq','queuedFilterTypeRejectedAfterInvalidFeedback','profileBassUnitsLimitsAndResetKeepSavedEq','du561StereoSpatialAndQueuedInvalidFeedbackGuard','profileSubwooferCutoffsAndRealAmplifierCommand','c7738TimingGatesGroupsAndResetKeepSavedEq','queuedC7738DelayRejectedAfterSurroundDisable']:assert report.get(key),key
print('Repository, group isolation and Binder checks passed.',flush=True)
if not a.profiles_only and not a.bass_only and not a.spatial_only and not a.subwoofer_only and not a.timing_only:
 run('shell','am','force-stop','dev.crown.headunit');page('SUBWOOFER');tap('DSP controls')
 assert value('Front high-pass')=='Full';tap('Increase Front high-pass');assert value('Front high-pass')=='21 Hz'
 assert value('Front low-pass')=='Full';tap('Decrease Front low-pass');assert value('Front low-pass')=='19900 Hz'
 tap('Restore filters');assert any('supported filters to Full' in (n.get('content-desc') or '') for n in tree().iter('node'));tap('Restore defaults')
 assert value('Front high-pass')=='Full';assert value('Front low-pass')=='Full'
 page();assert value('Front bass frequency')=='Off';tap('Increase Front bass frequency');assert value('Front bass frequency')=='68 Hz'
 tap('Increase Front bass level');assert value('Front bass level')=='1'
 tap('Restore bass');tap('Restore defaults');assert value('Front bass frequency')=='Off'
 print('Filters and bass UI passed.',flush=True)
 page();assert value('Front left delay')=='2.00 ms';tap('Increase Front left delay');assert value('Front left delay')=='2.08 ms'
 page();tap('Channel delay');r=row('Front left delay');assert not visible(r,'Increase Front left delay')
 tap('Restore timing');assert any('Enable delay.' in (n.get('content-desc') or '') for n in tree().iter('node'));tap('Restore defaults')
 assert value('Front left delay')=='2.00 ms'
 page();r=row('Total level');assert not visible(r,'Increase Total level')
 page();tap('Stereo enhancement');tap('Increase Total level');assert value('Total level')=='1'
 tap('Restore enhancement');tap('Restore defaults');r=row('Total level');assert not visible(r,'Increase Total level')
 print('Delay and enhancement enable/default UI passed.',flush=True)
 page();stage('unknownEnable');page();r=row('Front left delay');assert visible(r,'Delay state unavailable');assert not visible(r,'Increase Front left delay')
 page();r=row('Total level');assert visible(r,'Enhancement state unavailable');assert not visible(r,'Increase Total level')
 page();tap('Restore filters');stage('chip7');tap('Restore defaults')
 assert any('DSP changed; select the setting again' in (n.get('text') or n.get('content-desc') or '') for n in tree().iter('node'))
 tap('Cancel');r=tree();assert visible(r,'DSP controls unavailable for this chip');assert not any((n.get('content-desc') or '').startswith('Increase ') for n in r.iter('node'))
 assert visible(r,'Not installed')
 run('shell','am','force-stop','dev.crown.headunit');page('SOURCE_LEVELS');stage('trimOverflow');page('SOURCE_LEVELS')
 r=row('Radio');assert value('Radio')=='10';assert visible(r,'Reported 15 · limit 10 FYT steps');assert not visible(r,'Increase Radio')
 tap('Decrease Radio');assert value('Radio')=='9';assert visible(row('Radio'),'0–10 FYT steps')
 print('Source trim saturation and retained raw feedback UI passed.',flush=True)
 report.update({'subwooferEntryUi':True,'filterUnitsAndBypassUi':True,'bassCenterAndLevelUi':True,'delayEnabledAndNominalMsUi':True,'enhancementEnabledAndDefaultsUi':True,'unknownEnableReadOnlyUi':True,'staleRestoreAndUnsupportedProfileUi':True,'absentFactoryAudioUi':True,'debug_apk_sha256':digest})
 report['sourceTrimSaturationUi']=True
if not a.bass_only and not a.spatial_only and not a.subwoofer_only and not a.timing_only:
 for chip in (12,13):
  run('shell','am','force-stop','dev.crown.headunit');page();stage('chip'+str(chip));page()
  assert value('Front high-pass')=='Full';tap('Increase Front high-pass');assert value('Front high-pass')=='21 Hz'
  assert value('Front low-pass')=='Full';tap('Decrease Front low-pass');assert value('Front low-pass')=='19900 Hz'
  if chip==13:
   assert value('Rear high-pass')=='Full';tap('Increase Rear high-pass');assert value('Rear high-pass')=='21 Hz'
   assert value('Rear low-pass')=='Full';tap('Decrease Rear low-pass');assert value('Rear low-pass')=='19900 Hz'
  else:
   assert not visible(tree(),'Rear high-pass')
  page();tap('High-pass type');tap('Bessel');page();assert visible(row('High-pass type'),'Bessel')
  page();tap('Low-pass type');tap('Nink');page();assert visible(row('Low-pass type'),'Nink')
  page();assert value('Front high-pass')=='21 Hz';assert value('Front low-pass')=='19900 Hz'
  page();tap('Restore filters');tap('Restore defaults')
  assert value('Front high-pass')=='Full';assert value('Front low-pass')=='Full'
  if chip==13:assert value('Rear high-pass')=='Full';assert value('Rear low-pass')=='Full'
  page();assert visible(row('High-pass type'),'Butterworth');assert visible(row('Low-pass type'),'Butterworth')
  page();stage('typeUnknown');page();assert not visible(tree(),'High-pass type')
  assert visible(row('Low-pass type'),'Butterworth');assert not visible(tree(),'High-pass type')
  print('Chip '+str(chip)+' type selections, cutoff preservation and defaults passed.',flush=True)
  page();tap('Low-pass type');stage('typeChip7');tap('Bessel')
  assert any('DSP changed; select the setting again' in (n.get('text') or n.get('content-desc') or '') for n in tree().iter('node'))
  run('shell','input','keyevent','4');stage('chip'+str(chip));page();unsupported=tree()
  assert not visible(unsupported,'Front bass level');assert not visible(unsupported,'Channel delay')
  assert not visible(unsupported,'Restore bass');assert not visible(unsupported,'Restore timing')
  report['chip'+str(chip)+'FilterTypeSelectionsResetAndStaleUi']=True
  report['chip'+str(chip)+'FiltersAndResetUi']=True
  print('Chip '+str(chip)+' filter/reset UI passed.',flush=True)
if a.bass_only:
 for chip in (12,13):
  run('shell','am','force-stop','dev.crown.headunit');page();stage('bass'+str(chip));page()
  assert value('Front bass frequency')=='Off';tap('Increase Front bass frequency')
  assert value('Front bass frequency')==('31 Hz' if chip==12 else '68 Hz')
  page();tap('Increase Front bass level');assert value('Front bass level')=='1'
  if chip==12:
   page();tap('Bass boost');page();stage('bassOverflow');page()
   assert value('Front bass level')=='10';assert visible(row('Front bass level'),'Reported 12 · limit 10 FYT steps')
   assert not visible(row('Front bass level'),'Increase Front bass level')
  else:
   page();assert value('Rear bass frequency')=='Off';tap('Increase Rear bass frequency');assert value('Rear bass frequency')=='68 Hz'
   page();tap('Increase Rear bass level');assert value('Rear bass level')=='1'
  page();tap('Restore bass')
  if chip==12:assert any('stereo/spatial enhancement' in (n.get('text') or n.get('content-desc') or '') for n in tree().iter('node'))
  tap('Restore defaults');page();assert value('Front bass frequency')=='Off';assert value('Front bass level')=='0'
  if chip==13:page();assert value('Rear bass frequency')=='Off';assert value('Rear bass level')=='0'
  report['chip'+str(chip)+'BassUnitsLevelsAndResetUi']=True
  print('Chip '+str(chip)+' bass UI passed.',flush=True)
if a.spatial_only:
 run('shell','am','force-stop','dev.crown.headunit');page();stage('bass12');page()
 stereo=scan(lambda n:matches(n,'Stereo widening'));assert stereo.get('checked')=='true'
 click(stereo);assert scan(lambda n:matches(n,'Stereo widening')).get('checked')=='false'
 page();assert value('Spatial level')=='8';assert not visible(tree(),'Channel delay');tap('Increase Spatial level');assert value('Spatial level')=='9'
 tap('Increase Spatial level');assert value('Spatial level')=='10';assert not visible(row('Spatial level'),'Increase Spatial level')
 page();tap('Restore bass');tap('Restore defaults');page();assert value('Spatial level')=='Off'
 page();assert scan(lambda n:matches(n,'Stereo widening')).get('checked')=='false'
 page();stage('spatialUnknown');page();row('Restore bass')
 assert not visible(tree(),'Stereo widening');assert not visible(tree(),'Spatial level')
 stage('bass13');page();row('Restore bass');assert not visible(tree(),'Stereo widening');assert not visible(tree(),'Spatial level')
 report['du561StereoSpatialLevelsResetAndProfileGatesUi']=True
 print('DU561 stereo/spatial UI passed.',flush=True)
if a.subwoofer_only:
 for chip in (12,13):
  run('shell','am','force-stop','dev.crown.headunit');page('SUBWOOFER');stage('sub'+str(chip));page('SUBWOOFER')
  label='Subwoofer cutoff' if chip==12 else 'Subwoofer high-pass'
  assert value(label)==('200 Hz' if chip==12 else '80 Hz');tap('Increase '+label)
  assert value(label)==('210 Hz' if chip==12 else '90 Hz')
  if chip==13:
   assert value('Subwoofer low-pass')=='120 Hz';tap('Increase Subwoofer low-pass');assert value('Subwoofer low-pass')=='130 Hz'
   page('SUBWOOFER');assert value(label)=='90 Hz'
  page('SUBWOOFER');amp=scan(lambda n:matches(n,'Amplifier output'));assert amp.get('checked')=='true'
  click(amp);assert scan(lambda n:matches(n,'Amplifier output')).get('checked')=='false'
  stage('subUnknown');page('SUBWOOFER');assert not visible(tree(),'Amplifier output')
  assert not visible(tree(),label)
  if chip==13:assert value('Subwoofer low-pass')=='130 Hz'
  report['chip'+str(chip)+'SubwooferCutoffsAndAmplifierUi']=True
  print('Chip '+str(chip)+' subwoofer/amp UI passed.',flush=True)
if a.subwoofer_only:
 stage('ampOther');page('SUBWOOFER');amp=scan(lambda n:matches(n,'Amplifier output'));assert amp.get('checked')=='true'
 click(amp);assert scan(lambda n:matches(n,'Amplifier output')).get('checked')=='false'
 report['globalAmplifierIndependentOfDspProfileUi']=True
if a.timing_only:
 run('shell','am','force-stop','dev.crown.headunit');page();stage('timing13');page()
 assert scan(lambda n:matches(n,'Surround processing')).get('checked')=='true'
 page();assert value('Front left delay')=='2.00 ms';tap('Increase Front left delay');assert value('Front left delay')=='2.08 ms'
 page();assert value('Front group delay')=='0.00 ms';tap('Increase Front group delay');assert value('Front group delay')=='0.08 ms'
 page();assert value('Rear group delay')=='0.00 ms';tap('Increase Rear group delay');assert value('Rear group delay')=='0.08 ms'
 page();stage('timingOff');page();assert not visible(row('Front left delay'),'Increase Front left delay')
 page();tap('Restore timing');assert any('current on/off state is kept' in (n.get('text') or n.get('content-desc') or '') for n in tree().iter('node'))
 tap('Restore defaults');page();assert value('Front left delay')=='2.00 ms';assert not visible(row('Front left delay'),'Increase Front left delay')
 page();assert scan(lambda n:matches(n,'Surround processing')).get('checked')=='false'
 click(scan(lambda n:matches(n,'Surround processing')));page();assert value('Front group delay')=='0.00 ms'
 page();assert value('Rear group delay')=='0.00 ms'
 report['c7738SurroundEnableIndividualGroupDelaysAndRestoreUi']=True
 print('C7738 timing/surround UI passed.',flush=True)
run('shell','am','force-stop','dev.crown.headunit')
report['debug_apk_sha256']=digest
report['profileFiltersOnlyUi']=a.profiles_only
report['profileBassOnlyUi']=a.bass_only
report['du561SpatialOnlyUi']=a.spatial_only
report['ui_scroll_failures']=scroll_failures
report['subwooferOnlyUi']=a.subwoofer_only
report['timingOnlyUi']=a.timing_only
path=ROOT/('android/docs/dsp-timing-c7738-emulator-results.json' if a.timing_only else 'android/docs/dsp-subwoofer-emulator-results.json' if a.subwoofer_only else 'android/docs/dsp-spatial-profile-emulator-results.json' if a.spatial_only else 'android/docs/dsp-bass-profile-emulator-results.json' if a.bass_only else 'android/docs/dsp-filter-profile-emulator-results.json' if a.profiles_only else 'android/docs/dsp-effects-emulator-results.json');path.write_text(json.dumps(report,indent=2)+'\n')
print(f'Passed C7738 timing/surround UI. {path}' if a.timing_only else f'Passed portable subwoofer/amp UI. {path}' if a.subwoofer_only else f'Passed DU561 stereo/spatial UI. {path}' if a.spatial_only else f'Passed DU561/C7738 bass and reset UI. {path}' if a.bass_only else f'Passed DU561/C7738 filter and reset UI. {path}' if a.profiles_only else f'Passed DSP filters, bass, delay, enhancement and restore UI. {path}')
