"""Build Android VectorDrawables from shared SVGs."""
from pathlib import Path
import xml.etree.ElementTree as ET
ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'assets/icons'
# ISO symbols: import-iso-icons.py; step marker: clean-assets.swift. Preserve each SVG fill rule.
for file in ASSETS.glob('*.svg'):
 svg = ET.fromstring(file.read_text())
 _,_,w,h = svg.attrib['viewBox'].split()
 paths = ''.join(f'  <path android:fillColor="#FFFFFFFF" android:fillType="{"evenOdd" if p.attrib.get("fill-rule") == "evenodd" else "nonZero"}" android:pathData="{p.attrib["d"]}"/>\n' for p in svg)
 (ROOT/'android/drawable'/('climate_'+file.stem.replace('-','_')+'.xml')).write_text(f'<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{w}dp" android:height="{h}dp" android:viewportWidth="{w}" android:viewportHeight="{h}">\n{paths}</vector>\n')
print("Built", len(list(ASSETS.glob("*.svg"))), "Android VectorDrawables")
