"""Build an isolated CPython layout from installed distributions, never a venv copy."""
import hashlib
import json
import os
import shutil
import sys
from importlib import metadata
from pathlib import Path
from packaging.requirements import Requirement
from packaging.utils import canonicalize_name

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / 'tmp/desktop'
OUT = Path(os.environ['LOCALAPPDATA']) / 'LifeLens-Build' / 'candidate'
PY = OUT / 'runtime'
SITE = PY / 'packages'
EXCLUDE = {'tests','test','__pycache__','benchmarks','examples','docs','samples'}
DENY = {'.pyc','.pyo','.log','.pdf','.docx','.doc','.xlsx','.db','.sqlite','.ipynb','.env',
        '.npz','.faiss','.pkl','.pem','.key','.mp4','.onnx','.safetensors','.pth','.apk'}
def copy(src, dst):
    assert src.is_file() and not src.is_symlink()
    dst.parent.mkdir(exist_ok=True,parents=True)
    shutil.copyfile(src,dst)

def runtime():
    assert sys.version_info[:2] == (3,12) and sys.maxsize > 2**32
    base = Path(sys.base_prefix)
    PY.mkdir(parents=True)
    for name in ['python.exe','python3.dll','python312.dll','vcruntime140.dll','vcruntime140_1.dll','LICENSE.txt']:
        copy(base/name,PY/name)
    for folder in ['DLLs','Lib']:
        for parent,dirs,files in os.walk(base/folder):
            dirs[:] = [d for d in dirs if d not in EXCLUDE | {'site-packages','ensurepip','idlelib','venv','tkinter','turtledemo'}]
            for name in files:
                src=Path(parent)/name
                if src.suffix in {'.py','.dll','.pyd'} and not name.startswith(('_test','_tk','tcl','tk8')):
                    copy(src,PY/src.relative_to(base))
    (PY/'python312._pth').write_text('.\nDLLs\nLib\npackages\ncode\n')
    todo='fastapi uvicorn python-multipart pydantic-settings numpy pillow regex filelock py3langid faiss-cpu pypdf pymupdf pytesseract sentence-transformers open-clip-torch certifi'.split()
    included={}
    while todo:
        name=canonicalize_name(todo.pop())
        if name in included: continue
        assert not name.startswith(('nvidia','cuda'))
        dist=metadata.distribution(name)
        included[name]=dist.version
        print(name,dist.version,flush=True)
        for spec in dist.requires or ():
            req=Requirement(spec)
            if not req.marker or req.marker.evaluate({'extra':''}):
                todo.append(req.name)
        for f in dist.files or ():
            if f.is_absolute() or '..' in f.parts or EXCLUDE.intersection(f.parts): continue
            if f.suffix.lower() in DENY and not (name=='certifi' and f.name=='cacert.pem'): continue
            if f.name in ('direct_url.json','RECORD','INSTALLER','REQUESTED') or f.suffix in {'.exe','.lib','.pdb'}: continue
            if name=='torch' and f.parts[1:2] in [('include',),('share',)]: continue
            copy(Path(f.locate()),SITE/f)
    (OUT/'dependencies.json').write_text(json.dumps(included,sort_keys=True,indent=2))
    sdk=TOOLS/'sdk'
    for part in ['Core','WinForms']:
        name='Microsoft.Web.WebView2.'+part+'.dll'
        copy(sdk/'lib/net462'/name,OUT/name)
    copy(sdk/'runtimes/win-x64/native/WebView2Loader.dll',OUT/'WebView2Loader.dll')
    for f in (sdk/'LICENSE.txt',ROOT/'LICENSE'):
        if f.exists():copy(f,OUT/('WebView2-License.txt' if f.suffix else 'LifeLens-License.txt'))
    ocr=Path(os.environ['LIFELENS_OCR_BUILD'])
    for f in [ocr/'tesseract.exe',*ocr.glob('*.dll')]:
        copy(f,OUT/'ocr'/f.name)
    from PIL import Image, ImageDraw
    icon=Image.new('RGBA',(256,256))
    pen=ImageDraw.Draw(icon)
    pen.rounded_rectangle((0,0,255,255),60,'#0d332c')
    for i in range(6):
        pen.arc((34,34,222,222),i*60+6,i*60+54,'#a5eedb',width=30)
    pen.ellipse((85,85,171,171),fill='#fff6e9')
    icon.save(TOOLS/'LifeLens.ico',sizes=[(i,i) for i in (16,32,48,64,128,256)])

def application():
    for package,names in {'services':'__init__ vector_db indexing multilingual ocr text_embedding image_embedding search_service',
                          'models':'__init__ indexing search',
                          'desktop':'__init__ server library manager'}.items():
        for name in names.split():
            path=Path(package)/(name+'.py')
            copy(ROOT/path,PY/'code'/path)
    copy(ROOT/'desktop/catalog.json',PY/'code/desktop/catalog.json')
    web=TOOLS/'web'
    if (OUT/'web').exists():
        for asset in (OUT/'web/assets').glob('index-*'):
            if asset.suffix in {'.js','.css'}: asset.unlink()
    for file in [web/'index.html',*(web/'assets').glob('index-*.js'),*(web/'assets').glob('index-*.css')]:
        copy(file,OUT/'web'/file.relative_to(web))

if __name__=='__main__':
    if 'runtime' in sys.argv:runtime()
    if 'app' in sys.argv: application()

