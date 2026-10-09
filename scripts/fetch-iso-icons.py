#!/usr/bin/env python3
"""Fetch original Wikimedia vectorizations using curl, not browser automation."""
import subprocess
from pathlib import Path
root=Path(__file__).resolve().parents[1]/'assets/vendor/iso7000'
root.mkdir(parents=True,exist_ok=True)
for number,directory in [('1865','5/52'),('1866','5/5b'),('1867','3/32'),('1860A','0/0c'),('1860B','0/07'),('0089','9/9c')]:
    url=f'https://upload.wikimedia.org/wikipedia/commons/{directory}/ISO_7000_-_Ref-No_{number}.svg'
    subprocess.run(['curl','-sS','-L','--fail','--max-time','30',url,'-o',str(root/f'{number}.svg')],check=True)
    print('Downloaded',number)
