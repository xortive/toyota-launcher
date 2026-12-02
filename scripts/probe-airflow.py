#!/usr/bin/env python3
"""Bounded live airflow probes recovered from installed FYT drivers. No profile switching."""
import argparse, datetime, json, os, pathlib, queue, re, subprocess, threading, time

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--adb',default=os.path.expanduser('~/Library/Android/sdk/platform-tools/adb'))
p.add_argument('--serial',default='192.168.1.134:5555')
p.add_argument('--amp-start',type=int,default=127,help='First amplifier value for --amp-descend; FytProbeService accepts 40–127 (default 127)')
p.add_argument('--amp-descend',type=int,metavar='COUNT',help='Send COUNT descending amplifier byte values starting at --amp-start (1–16 per batch)')
p.add_argument('--command',type=int,help='Send one diagnostic module 7 command after a baseline snapshot')
p.add_argument('--values',default='0',help='Comma-separated integers for --command')
p.add_argument('--test-id',default='single-probe')
p.add_argument('--run',action='store_true',help='Send the fixed candidate list; otherwise snapshot only')
p.add_argument('--check-transport',action='store_true',help='Test and restore DUAL through the candidate packet transport')
p.add_argument('--manual-fan',action='store_true',help='Step fan up using the verified IS300 key to leave AUTO before testing')
p.add_argument('--power-on',action='store_true',help='Use verified IS300 power/fan keys if needed before the batch')
p.add_argument('--output',default='/private/tmp/crown-airflow-probes.json')
a=p.parse_args(); adb=[a.adb,'-s',a.serial]
candidates=[(f'Toyota-3D-{key}',[227,0x3d,2,key,1]) for key in (29,27,28,26)]
candidates += [(f'GM-RAM-C6-{key}',[227,0xc6,2,key,1]) for key in (17,16,18,15)]
candidates += [(f'Toyota-83-mode-{mode}',[227,0x83,2,6,mode]) for mode in range(5)]
candidates += [(f'Toyota-E0-{key}',[227,0xe0,2,key,1]) for key in (29,27,28,26)]
log=subprocess.Popen(adb+['logcat','-T','1','-v','brief','CrownProbe:I','*:S'],stdout=subprocess.PIPE,text=True)
lines=queue.Queue()
def read():
    for line in log.stdout: lines.put(line.rstrip())
threading.Thread(target=read,daemon=True).start()
records=[]
def probe(name,command,values):
    result={'id':name,'command':command,'values':values,'time':datetime.datetime.now(datetime.timezone.utc).isoformat(),'log':[]}
    args=adb+['shell','am','startservice','-n','dev.crown.headunit/.FytProbeService','--ei','command',str(command),'--es','values',','.join(map(str,values)),'--es','testId',name]
    subprocess.run(args,check=True,capture_output=True,text=True,timeout=10)
    deadline=time.monotonic()+10
    while time.monotonic()<deadline:
        try: line=lines.get(timeout=.2)
        except queue.Empty: continue
        result['log'].append(line)
        for phase in ('Before','After'):
            match=re.search(rf'{phase} {re.escape(name)}: (\{{.*\}})',line)
            if match: result[phase.lower()]=json.loads(match[1])
        if f'Complete {name}' in line: break
    else: raise RuntimeError(f'No completion received for {name}; batch stopped')
    records.append(result)
    pathlib.Path(a.output).write_text(json.dumps(records,indent=2)+'\n')
    if 'before' not in result or 'after' not in result: raise RuntimeError('Missing snapshots; batch stopped')
    diff={k:[result['before'].get(k),v] for k,v in result['after'].items() if result['before'].get(k)!=v}
    print(name,json.dumps(diff),flush=True)
    time.sleep(.2) # Allow Android to finish destroying the completed service.
    return result,diff
try:
    base,_=probe('baseline',-1,[0]); state=base['after']
    if a.amp_descend is not None:
        if not 1<=a.amp_descend<=16: raise RuntimeError('Use 1–16 values per batch')
        if not 40+a.amp_descend-1<=a.amp_start<=127: raise RuntimeError('Amplifier values must stay in 40–127, matching FytProbeService')
        if state.get('1000') not in ('3080631','3146167'): raise RuntimeError('IS300 required')
        for value in range(a.amp_start,a.amp_start-a.amp_descend,-1):
            result,diff=probe(f'amp-descend-{value}',1030,[227,0x84,2,7,value])
            if result['after'].get('1000')!=state['1000']: raise RuntimeError('Profile changed; stopped')
            if '142' in diff:
                print('AMPLIFIER FEEDBACK CHANGED; stopping for inspection',flush=True)
                break
    if a.command is not None:
        probe(a.test_id,a.command,[int(v) for v in a.values.split(',')])
    if a.check_transport:
        if state.get('1000') not in ('3080631','3146167') or state.get('14') not in ('0','1'):
            raise RuntimeError('IS300 and known DUAL state required')
        first,diff=probe('transport-DUAL',1030,[227,0xe0,2,16,1])
        if first['after'].get('14')!=state['14']:
            second,_=probe('restore-DUAL',1030,[227,0xe0,2,16,1])
            if second['after'].get('14')!=state['14']: raise RuntimeError('DUAL restoration was not confirmed')
            print('TRANSPORT CONFIRMED: DUAL toggled and restored',flush=True)
        else: print('TRANSPORT NOT CONFIRMED: DUAL feedback unchanged',flush=True)
    if a.run:
        if state.get('1000') not in ('3080631','3146167'): raise RuntimeError('Select IS300 first; no test commands sent')
        if a.power_on and state.get('10')=='0':
            prepared,_=probe('prepare-power',0,[1,1]); state=prepared['after']
        if a.power_on and state.get('10')=='1' and state.get('21')=='0':
            prepared,_=probe('prepare-fan',0,[10,1]); state=prepared['after']
        if a.manual_fan and state.get('13')=='1':
            prepared,_=probe('prepare-manual-fan',0,[10,1]); state=prepared['after']
            if state.get('13')!='0': raise RuntimeError('AUTO remains active; batch stopped')
        if state.get('10')!='1' or state.get('21') in (None,'0'): raise RuntimeError('Climate must be on with fan running; no test commands sent')
        for name,values in candidates:
            result,diff=probe(name,1030,values)
            if result['after'].get('1000')!=state['1000']: raise RuntimeError('Profile changed; batch stopped')
            unrelated=set(diff)-{'18','19','20','1001'}
            if unrelated: raise RuntimeError(f'Non-airflow feedback changed: {sorted(unrelated)}; batch stopped for inspection')
            if any(k in diff for k in ('18','19','20')): print('AIRFLOW CHANGED: repeat this candidate independently to verify attribution',flush=True)
finally:
    log.terminate()
    try: log.wait(timeout=3)
    except subprocess.TimeoutExpired: log.kill()
