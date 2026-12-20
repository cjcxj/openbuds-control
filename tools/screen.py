"""Capture the native app on a dedicated emulator. Only act on its own UI."""
import io
import subprocess
import sys
import time
from pathlib import Path
from xml.etree import ElementTree
from PIL import Image

def adb(*args):
    return subprocess.check_output(['adb','-s','emulator-5588',*args],timeout=25)

def dump():
    for _ in range(2):
        raw=adb('exec-out','uiautomator','dump','/dev/tty')
        if b'<?xml' in raw and b'</hierarchy>' in raw:
            return ElementTree.fromstring(raw[raw.index(b'<?xml'):raw.index(b'</hierarchy>')+12])
    raise RuntimeError('UI busy. Use tap=x,y on a known screen. '+raw[:140].decode(errors='replace'))

def capture(name):
    img=Image.open(io.BytesIO(adb('exec-out','screencap','-p')))
    img.thumbnail((540,1200),Image.Resampling.LANCZOS)
    img.save(Path(__file__).resolve().parents[1]/'docs'/('screen-'+name+'.png'))

for op in sys.argv[1:]:
    if op.startswith('@'):
        capture(op[1:]); continue
    if op.startswith('wait='):
        time.sleep(float(op[5:])); continue
    if op.startswith('tap='):
        if b'io.github.cjcxj.openbudscontrol' not in next((s for s in adb('shell','dumpsys','window').splitlines() if b'mCurrentFocus=' in s),b''):
            raise RuntimeError('Native app is not in the foreground')
        x,y=map(int,op[4:].split(','))
        adb('shell','input','tap',str(x),str(y)); time.sleep(.5); continue
    if op=='back':
        adb('shell','input','keyevent','4'); continue
    if op=='scroll':
        adb('shell','input','swipe','485','1780','485','620','400'); continue
    if op=='launch':
        print(adb('shell','am','start','-W','-n','io.github.cjcxj.openbudscontrol/.MainActivity').decode()); continue
    nodes=dump().findall('.//node')
    labels=[n.get('text') or n.get('content-desc') for n in nodes]
    if op=='list':
        print(' '.join(label for label in labels if label)); continue
    matches=[n for n,label in zip(nodes,labels) if label==op and n.get('package')=='io.github.cjcxj.openbudscontrol']
    if not matches: raise ValueError((op,[x for x in labels if x]))
    import re
    x,y,r,b=map(int,re.findall('[0-9]+',matches[0].get('bounds')))
    adb('shell','input','tap',str((x+r)//2),str((y+b)//2))
    print('tap',op,flush=True)
    time.sleep(.5)
