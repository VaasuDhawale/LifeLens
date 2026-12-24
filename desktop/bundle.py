"""Generate a file allowlist for install and exact uninstall. Run after staging."""
import hashlib
import json
import re
from stage import ROOT, TOOLS, OUT

paths=[]
dirs=set()
deny={'.pdf','.docx','.mp4','.apk','.npz','.safetensors','.traineddata','.pkl','.key','.keystore','.db','.jks','.faiss','.log','.sqlite','.env','.zip','.pyc','.bak','.jpg','.png','.xlsx'}
for file in OUT.rglob('*'):
    assert not file.is_symlink() and not file.is_junction()
    if not file.is_file():continue
    p=file.relative_to(OUT)
    if file.suffix.lower() in {'.whl','.csv','.jpg','.a','.h','.cpp','.pyx','.pxd','.cu','.lock'} or '.csv.gz' in file.name:
        continue
    assert not set(x.lower() for x in p.parts).intersection({'.git','node_modules','uploads','storage','test_data','.venv','__pycache__','tests','database','tmp'})
    assert file.suffix.lower() not in deny and '$' not in str(p),p
    if p.parts[0] not in ('web','ocr','runtime'):
        assert str(p) in ('LifeLens.exe','dependencies.json','LifeLens-License.txt','WebView2-License.txt',
                          'Microsoft.Web.WebView2.Core.dll','Microsoft.Web.WebView2.WinForms.dll','WebView2Loader.dll')
    if p.parts[0]=='web':
        assert (TOOLS/p).read_bytes()==file.read_bytes()
        if p.suffix=='.js':
            content=file.read_text('utf-8')
            assert all(s in content for s in ['Welcome to LifeLens AI','Find anything.','Manage Folders'])
            assert not any(f.name in content for f in (ROOT/'test_data').iterdir())
    if str(p).startswith('runtime\\code\\') and p.suffix in ('.py','.json'):
        assert (ROOT/p.relative_to('runtime/code')).read_bytes()==file.read_bytes()
    paths.append(p)
    dirs.update(p.parents)
paths.sort()
with (TOOLS/'remove.nsh').open('w', encoding='utf-8-sig') as stream:
    for p in paths:
        print(f'Delete "$R8\\{p}"',file=stream)
    for d in sorted(dirs,key=lambda d:-len(d.parts)):
        print('RMDir "$R8'+('\\'+str(d) if d.parts else '')+'"',file=stream)
with (TOOLS/'install.nsh').open('w',encoding='utf-8-sig') as stream:
    current=None
    for p in paths:
        if p.parent!=current:
            current=p.parent
            print('SetOutPath "$INSTDIR\\pending'+('\\'+str(current) if current.parts else '')+'"',file=stream)
        print('File "'+str(OUT/p)+'"',file=stream)
(TOOLS/'payload.json').write_text(json.dumps({str(p):hashlib.file_digest((OUT/p).open('rb'),'sha256').hexdigest() for p in paths}))
print(len(paths),'payload files verified')
