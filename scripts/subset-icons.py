"""Regenerate the bundled icon font after adding Material Symbols (fonttools[woff])."""
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1] / 'merchant-front'
font = root / 'node_modules/material-symbols/material-symbols-outlined.woff2'
target = root / 'src/assets/icons.woff2'
target.parent.mkdir(exist_ok=True)
words = set()
for path in (root / 'src').rglob('*'):
    if path.suffix in ('.vue', '.ts'):
        words.update(re.findall('[a-z0-9_]+', path.read_text('utf8')))
with tempfile.TemporaryDirectory() as tmp:
    xml = Path(tmp) / 'font.ttx'
    subprocess.run([sys.executable, '-m', 'fontTools.ttx', '-q', '-t', 'GSUB', '-t',
                    'cmap', '-o', xml, font], check=True)
    tree = ET.parse(xml)
chars = {m.get('name'): chr(int(m.get('code'), 16)) for m in tree.findall('.//map')
         if int(m.get('code'), 16) < 128}
glyphs = set()
for group in tree.findall('.//LigatureSet'):
    for lig in group:
        parts = [group.get('glyph'), *lig.get('components').split(',')]
        name = ''.join(chars.get(p, '?') for p in parts)
        if name in words:
            glyphs.add(lig.get('glyph'))
if not glyphs:
    raise RuntimeError('No icon ligatures found')
subprocess.run([sys.executable, '-m', 'fontTools.subset', font, '--flavor=woff2',
                '--text=abcdefghijklmnopqrstuvwxyz_0123456789', '--no-layout-closure',
                '--glyphs=' + ','.join(sorted(glyphs)), '--output-file=' + str(target)], check=True)
print(len(glyphs), 'icons,', target.stat().st_size, 'bytes')
