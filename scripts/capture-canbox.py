#!/usr/bin/env python3
"""Passively capture FYT module 7/1019 MCU-forwarded bytes. No CAN-box writes."""
import argparse
import collections
import datetime
import json
import pathlib
import queue
import re
import subprocess
import threading
import time


def decode_lz(chunks):
    """Extract checksum-valid 2E/opcode/length/payload/checksum frames across chunks.

    Keep the original chunks too: 1019 can carry other MCU message formats.
    """
    data = bytes(value for chunk in chunks for value in chunk)
    frames = []
    offset = 0
    while offset + 4 <= len(data):
        if data[offset] != 0x2e:
            offset += 1
            continue
        size = data[offset + 2] + 4
        packet = data[offset:offset + size]
        if len(packet) == size and ((sum(packet[1:-1]) ^ 255) & 255) == packet[-1]:
            frames.append({'offset': offset, 'opcode': packet[1],
                           'payload': packet[3:-1].hex(), 'hex': packet.hex()})
            offset += size
        else:
            offset += 1
    return frames


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--adb', default=str(pathlib.Path.home() / 'Library/Android/sdk/platform-tools/adb'))
    parser.add_argument('--serial', default='192.168.1.134:5555')
    parser.add_argument('--seconds', type=int, default=15)
    parser.add_argument('--output', default='/private/tmp/crown-canbox-capture.json')
    args = parser.parse_args()
    if not 1 <= args.seconds <= 60:
        parser.error('--seconds must be 1–60')
    adb = [args.adb, '-s', args.serial]
    test_id = 'can-capture-' + str(time.time_ns())
    lines = queue.Queue()
    capture = {'started': datetime.datetime.now(datetime.timezone.utc).isoformat(),
               'serial': args.serial, 'seconds': args.seconds, 'writes': [], 'chunks': [], 'log': []}
    log = subprocess.Popen(adb + ['logcat', '-T', '1', '-v', 'brief', 'CrownProbe:I', '*:S'],
                           stdout=subprocess.PIPE, text=True)
    def read():
        for line in log.stdout:
            lines.put(line.rstrip())
    threading.Thread(target=read, daemon=True).start()
    try:
        subprocess.run(adb + ['shell', 'cmd', 'deviceidle', 'tempwhitelist', '-d', '15000',
                              'dev.crown.headunit'], check=True, capture_output=True, timeout=10)
        subprocess.run(adb + ['shell', 'am', 'startservice', '-n',
                              'dev.crown.headunit/.FytProbeService', '--ei', 'command', '-1',
                              '--es', 'values', '0', '--ez', 'rawCan', 'true',
                              '--ei', 'captureSeconds', str(args.seconds), '--es', 'testId', test_id],
                       check=True, capture_output=True, timeout=10)
        deadline = time.monotonic() + args.seconds + 10
        completed = False
        while time.monotonic() < deadline:
            try:
                line = lines.get(timeout=.2)
            except queue.Empty:
                continue
            capture['log'].append(line)
            match = re.search(rf'RawCAN {test_id}: ([\d,]+)', line)
            if match:
                capture['chunks'].append([int(v) for v in match[1].split(',')])
            if f'Complete {test_id}' in line:
                completed = True
                break
        capture['completed'] = completed
    finally:
        log.terminate()
        try:
            log.wait(timeout=3)
        except subprocess.TimeoutExpired:
            log.kill()
            log.wait()
        capture['frames'] = decode_lz(capture['chunks'])
        pathlib.Path(args.output).write_text(json.dumps(capture, indent=2) + '\n')
    counts = collections.Counter(f['opcode'] for f in capture['frames'])
    print(f"Captured {len(capture['chunks'])} chunks, {len(capture['frames'])} valid LZ frames")
    print('Opcodes:', ', '.join(f'0x{k:02X}={v}' for k, v in sorted(counts.items())) or 'none')
    print('Saved:', args.output)
    if not capture['completed']:
        raise SystemExit('Capture did not complete; see saved log')


if __name__ == '__main__':
    main()
