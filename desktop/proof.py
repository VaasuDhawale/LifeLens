"""Black-box packaged sidecar test. Use only unique, synthetic profiles."""
import json
import os
import subprocess
import secrets
import sys
import time
from pathlib import Path
import urllib.request
import urllib.error
from PIL import Image, ImageDraw, ImageFont

app=Path(sys.argv[1])
work=Path('tmp/desktop')/('proof-'+secrets.token_hex(6))
work=work.resolve()
source=work/'chosen Ω'
source.mkdir(parents=True)
(source/'Trip.txt').write_text('DAX report. A weekend vacation at a beach hotel in Goa. माझी सहल विज्ञान की किताबें',encoding='utf8')
(source/'Copy.txt').write_bytes((source/'Trip.txt').read_bytes())
scan=Image.new('RGB',(950,220),'white')
ImageDraw.Draw(scan).text((25,55),'ORCHID LANTERN 7429',fill='black',font=ImageFont.truetype('arial.ttf',64))
scan.save(source/'Scan.png')
frame=Image.new('RGB',(580,400),'skyblue')
draw=ImageDraw.Draw(frame)
draw.rectangle((0,250,580,400),'darkgreen')
draw.ellipse((360,30,440,110),'yellow')
draw.polygon([(0,300),(180,40),(350,300)],fill='gray')
draw.polygon([(180,300),(350,70),(560,300)],fill='dimgray')
frame.save(source/'Mountains.png')
profile=work/'profile'
metrics={}
opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))

def start(label):
    global proc,base,token
    timer=time.perf_counter()
    env=dict(os.environ,LIFELENS_PROFILE=str(profile),OMP_NUM_THREADS='2',HF_HUB_OFFLINE='1',
             HF_HUB_DISABLE_TELEMETRY='1',HF_HOME=str(profile/'Cache/hf'),TORCH_HOME=str(profile/'Cache/torch'),
             PATH=str(app/'runtime')+';'+os.environ['WINDIR']+'\\System32')
    token=secrets.token_hex(32)
    proc=subprocess.Popen([app/'runtime/python.exe','-IB','-m','desktop.server'],cwd=app,env=env,
                          stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=(work/'errors.log').open('ab'))
    proc.stdin.write((token+'\n').encode())
    proc.stdin.flush()
    port=int(proc.stdout.readline())
    base='http://127.0.0.1:'+str(port)
    for _ in range(100):
        try:
            if api('health')['basic']:break
        except OSError:time.sleep(.05)
    else:raise AssertionError('health')
    metrics[label+'_ready_ms']=round((time.perf_counter()-timer)*1000)
    print(label,'ready',metrics,flush=True)
    try:
        opener.open(base+'/api/v1/health')
        raise AssertionError('health exposed')
    except urllib.error.HTTPError as e:assert e.code==403
    print('dashboard bytes',len(opener.open(urllib.request.Request(base,headers={'X-LifeLens':token})).read()),flush=True)

def api(route='desktop',body=None):
    req=urllib.request.Request(base+'/api/v1/'+route,data=json.dumps(body).encode() if body else None,
                              headers={'X-LifeLens':token,'Content-Type':'application/json','Origin':base})
    return json.load(opener.open(req,timeout=120))

def stop():
    proc.stdin.close()
    assert proc.wait(timeout=18)==0

def search(query,mode='exact'):
    return api('search',dict(query=query,mode=mode))['results']

def until(condition,timeout=200):
    start=time.time()
    while time.time()-start < timeout:
        data=api()
        if condition(data):return data
        time.sleep(.25)
    print(data['progress'],[(k,v['status']) for k,v in data['models'].items()])
    raise AssertionError('timed out')

def control(action,**kw):return api('desktop',dict(action=action,**kw))

def report():
    (work/'metrics.json').write_text(json.dumps(metrics))
    print(metrics,flush=True)

try:
    start('first')
    print('known folders',len(api()['choices']),flush=True)
    assert api()['count']==0 and not api()['complete']
    control('add',value=str(source))
    state=until(lambda d:d['count']==4 and d['state']=='idle')
    print('basic',state['progress'],flush=True)
    startq=time.perf_counter()
    for _ in range(10):
        results=search('DAX')
        assert len(results)==1 and len(results[0]['metadata']['locations'])==2
    metrics['exact_mean_ms']=round((time.perf_counter()-startq)*100)
    assert search('माझी सहल') and search('विज्ञान की किताबें','keyword')
    from urllib.parse import urlencode
    url=base+'/api/v1/files/preview?'+urlencode({'path':str(source/'Trip.txt')})
    assert opener.open(urllib.request.Request(url,headers={'X-LifeLens':token})).read()==(source/'Trip.txt').read_bytes()
    print('basic preview, duplicate, Unicode ok',flush=True)
    for k in ['eng','text','visual']:
        before=time.perf_counter()
        control('Import',value=str(Path('tmp/desktop/offline',k).resolve()),model=k)
        state=until(lambda d:d['models'][k]['installed'] or 'failed' in d['models'][k]['status'])
        assert state['models'][k]['installed'], k
        time.sleep(.6)
        state=until(lambda d:d['state']=='idle')
        metrics[k+'_install_and_index_ms']=round((time.perf_counter()-before)*1000)
        print(k,state['progress'],flush=True)
        if k=='eng':metrics['english_ocr']=bool(search('ORCHID LANTERN'))
        if k=='text':
            metrics['semantic']=bool(search('vacation at the beach hotel in Goa','semantic'))
            metrics['hybrid']=bool(search('DAX report','hybrid'))
        if k=='visual':
            metrics['visual_matches']=api('search/visual?q=mountain%20landscape')['count']
        report()
    control('complete')
    stop()
    start('restart')
    state=until(lambda d:d['state']=='idle' and d['progress']['processed']>=4)
    metrics['restart']=state['progress']
    metrics['storage']=state['storage']
    assert api()['complete']
    control('remove',value=str(source),confirm=True)
    assert api()['count']==0 and not search('DAX') and (source/'Trip.txt').exists()
    stop()
    profile=work/'second'
    start('clean')
    assert not api()['complete'] and api()['count']==0 and not api()['folders'] and not search('DAX')
    report()
finally:
    if proc.poll() is None:stop()

