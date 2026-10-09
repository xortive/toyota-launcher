#!/usr/bin/env python3
"""Decode the supplied TOYO can_app.bin for offline analysis; never flashes it."""
import argparse
import hashlib
import json
import re
import struct
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    if args.input.resolve() == args.output.resolve():
        parser.error("input and output must differ")
    raw = args.input.read_bytes()
    decoded = bytes(((byte ^ 0x6D) - 0xAC) & 0xFF for byte in raw)
    if len(decoded) < 0x200:
        parser.error("image is too short")
    sp, reset = struct.unpack_from("<II", decoded)
    base = 0x08002000
    offset = (reset & ~1) - base
    # Known image's Keil reset stub: load SystemInit, call, load runtime, branch.
    if not (0x20000000 <= sp < 0x20040000 and reset & 1
            and 0 <= offset <= len(decoded) - 8
            and decoded[offset:offset + 8] == bytes.fromhex("0948804709480047")):
        parser.error("decoded image does not match the validated TOYO layout")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open("xb") as output:
        output.write(decoded)
    strings = [{"offset": hex(match.start()), "text": match.group().decode("ascii")}
               for match in re.finditer(rb"TOYO-[ -~]+", decoded)]
    print(json.dumps({"bytes": len(raw), "encoded_sha256": hashlib.sha256(raw).hexdigest(),
                      "decoded_sha256": hashlib.sha256(decoded).hexdigest(),
                      "load_address": hex(base), "initial_sp": hex(sp),
                      "reset_handler": hex(reset), "identifiers": strings,
                      "output": str(args.output)}, indent=2))


if __name__ == "__main__":
    main()
