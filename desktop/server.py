"""Desktop sidecar. Session credentials are delivered over inherited anonymous pipes."""
import os
import sys
import threading
import secrets
import socket
import tempfile
import json
import mimetypes
import shutil
import logging
from datetime import datetime, timezone
from pathlib import Path
from contextlib import asynccontextmanager
from typing import Literal

from fastapi import FastAPI, HTTPException, Request, UploadFile, Query
from fastapi.responses import Response, JSONResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field
import uvicorn

from desktop.library import Library, safe
from models.search import SearchRequest

def choices():
    import ctypes
    import uuid
    if os.name!='nt':
        return {}
    paths={}
    for label,ident in {
            'Desktop':'B4BFCC3A-DB2C-424C-B029-7FE99A87C641',
            'Documents':'FDD39AD0-238F-46AF-ADB4-6C85480369C7',
            'Downloads':'374DE290-123F-4565-9164-39C4925E467B',
            'Pictures':'33E28130-4E1E-4676-835A-98395C3BC3BB',
            'Videos':'18989B1D-99B5-455B-841C-AB7C74E4DDFC'}.items():
        ptr=ctypes.c_wchar_p()
        guid=ctypes.create_string_buffer(uuid.UUID(ident).bytes_le)
        if ctypes.windll.shell32.SHGetKnownFolderPath(guid,0x4000,None,ctypes.byref(ptr))==0:
            paths[label]=ptr.value
            ctypes.windll.ole32.CoTaskMemFree(ptr)
    for drive in os.listdrives():
        if ctypes.windll.kernel32.GetDriveTypeW(drive)==2:
            paths['Removable '+drive[:2]]=drive
    return paths


VERSION='0.1.1'
FIELDS='path,root,identity,size,mtime,kind,ocr,hash,saved,embedding is not null as semantic,picture is not null as visual'
MAX=25*1024*1024
API='/api/v1'


class Command(BaseModel):
    action: str = Field(max_length=32)
    value: str = Field(default='', max_length=4096)
    model: str = Field(default='', max_length=16)
    confirm: bool = False


def unique(rows):
    groups={}
    for r in rows:
        groups.setdefault(r['hash'],[]).append(r['path'])
    return groups


def file_info(row,locations):
    return dict(path=row['path'],file_name=Path(row['path']).name,file_type=row['kind'],
                size_bytes=row['size'],modified_at=datetime.fromtimestamp(row['mtime']/1e9,timezone.utc).isoformat(),
                indexed=True,metadata=dict(locations=locations,ocr_indexed=bool(row['ocr']),
                text_indexed=row['kind'] in ('text','pdf','docx') or bool(row['ocr']),
                visual_indexed=bool(row['visual'])))


def build(lib, token, authority, web=None):
    @asynccontextmanager
    async def lifespan(app):
        lib.worker.start()
        yield
        lib.manager.stop.set()
        lib.stop.set()
        lib.wake.set()
        lib.worker.join(3)
        if not lib.worker.is_alive():
            lib.db.close()

    app=FastAPI(docs_url=None,redoc_url=None,lifespan=lifespan,version=VERSION)
    origin='http://'+authority

    @app.middleware('http')
    async def private(request:Request, call_next):
        h=request.headers
        if (request.client.host!='127.0.0.1' or h.get('host')!=authority or
            h.get('origin',origin)!=origin or h.get('sec-fetch-site','none') not in ('none','same-origin') or
            not secrets.compare_digest(h.get('x-lifelens','').encode(),token.encode())):
            return Response(status_code=403)
        if request.method not in ('GET','HEAD'):
            size=h.get('content-length','')
            limit=MAX+65536 if request.url.path.endswith('/visual/image') else 65536
            if h.get('origin')!=origin or 'transfer-encoding' in h or not size.isdigit() or len(size)>10 or int(size)>limit:
                return Response(status_code=413)
        try:
            res=await call_next(request)
        except Exception:
            res=JSONResponse({'detail':'Unable to complete the local operation. Check storage and permissions.'},500)
        res.headers.update({'Cache-Control':'no-store','Referrer-Policy':'no-referrer',
            'X-Content-Type-Options':'nosniff','X-Frame-Options':'SAMEORIGIN',
            'Content-Security-Policy':"default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' blob: data:; object-src 'none'; base-uri 'none'; frame-ancestors 'self'; form-action 'none'"})
        return res

    @app.get(API+'/health')
    def health():
        return dict(status='ok',app_name='LifeLens AI',version=VERSION,environment='windows',basic=True)

    @app.get(API+'/index/status')
    def status():
        return dict(state=lib.state,indexed_files=len(lib.available(FIELDS)),
                    pending_files=max(0,lib.progress['discovered']-lib.progress['processed']),index_location='Local')

    @app.get(API+'/desktop')
    def dashboard():
        rows=lib.available(FIELDS)
        folders=[dict(path=str(p),online=lib.online(p,v),count=sum(r['root']==str(p) for r in rows))
                 for p,v in lib.folders().items()]
        jobs={k:dict(v) for k,v in lib.manager.jobs.items()}
        drives=[]
        if os.name=='nt':
            import ctypes
            drives=[d for d in os.listdrives() if ctypes.windll.kernel32.GetDriveTypeW(d) in (2,3)]
        return dict(choices=choices(),drives=drives,complete=bool(lib.sql("select 1 from prefs where key='complete'")),
                    progress=dict(lib.progress),state=lib.state,folders=folders,models=jobs,
                    saved=[r['path'] for r in rows if r['saved']], count=len(rows),
                    storage=lib.dbfile.stat().st_size,free=shutil.disk_usage(lib.root).free,
                    modelBytes=sum(f.stat().st_size for f in (lib.root/'Models').rglob('*') if f.is_file()),
                    cancelled=lib.cancelled)

    @app.post(API+'/desktop')
    def command(body:Command):
        action,value=body.action,body.value
        if action in ('remove','reset','Uninstall','clear','thumbnails') and not body.confirm:
            raise HTTPException(409,'Confirm this action first.')
        try:
            if action=='add':
                lib.authorize(value)
            elif action=='add-all-drives':
                lib.authorize_all_drives()
            elif action=='cancel-models':
                for k,v in lib.manager.jobs.items():
                    if v['status'] in ('Queued','Downloading','Paused'):
                        lib.manager.action(k,'Cancel')
            elif action=='remove':
                lib.revoke(value)
            elif action=='reset':
                lib.revoke()
            elif action=='complete':
                lib.write("insert or replace into prefs values ('complete','yes')")
            elif action in ('save','unsave'):
                if not lib.lookup(value):
                    raise ValueError('File is no longer available.')
                lib.write('update files set saved=? where path=?',(action=='save',value))
            elif action=='pause':
                lib.paused=True
            elif action=='resume':
                if lib.paused:
                    lib.paused=False
                else:
                    lib.resume()
            elif action=='cancel':
                lib.cancelled=True
                lib.write("insert or replace into prefs values ('stopped','yes')")
            elif action=='clear':
                # No persistent query log. The client drops the in-memory session.
                pass
            elif action=='thumbnails':
                for item in (lib.root/'Thumbnails').glob('*.thumb'):
                    item.unlink()
            elif body.model:
                if action=='Import' and not safe(Path(value)):
                    raise ValueError('Select a local folder containing the model.')
                lib.manager.action(body.model,action,value if action=='Import' else None)
            else:
                raise HTTPException(400,'Unknown action.')
        except ValueError as error:
            raise HTTPException(400,str(error)) from None
        except OSError:
            raise HTTPException(400,'Check your folder and disk permissions.') from None
        return dict(ok=True)

    @app.get(API+'/files')
    def files(limit:int=Query(100,ge=1,le=500),offset:int=Query(0,ge=0)):
        rows=lib.available(FIELDS)
        groups=unique(rows)
        return dict(files=[file_info(r,groups[r['hash']]) for r in rows[offset:offset+limit]],count=len(rows))

    @app.get(API+'/clusters')
    def clusters():
        rows=lib.available(FIELDS)
        groups=unique(rows)
        by_path={r['path']:r for r in rows}
        items=[dict(title='Identical copies · '+Path(paths[0]).name,size=len(paths),average_similarity=1,
                    source='SHA-256',files=[file_info(by_path[p],paths) for p in paths])
               for paths in groups.values() if len(paths)>1]
        return dict(clusters=items,count=len(items))

    @app.get(API+'/files/preview')
    def preview(path:str=Query(max_length=4096),download:bool=False):
        row=lib.lookup(path)
        if not row:
            raise HTTPException(404,'This file is no longer accessible.')
        kind=row['kind']
        mime=mimetypes.guess_type(path)[0]
        if kind=='text':
            mime='text/plain'
        elif kind=='pdf':
            mime='application/pdf'
        elif kind!='image' or mime not in ('image/jpeg','image/png','image/gif','image/webp','image/bmp'):
            mime='application/octet-stream'
            download=True
        with open(path,'rb') as source:
            data=source.read(row['size']+1)
        if len(data)!=row['size'] or not lib.lookup(path):
            raise HTTPException(409,'File changed. Refresh your library.')
        from urllib.parse import quote
        headers={'Content-Disposition':"attachment; filename*=UTF-8''"+quote(Path(path).name)} if download else {}
        return Response(data,media_type=mime,headers=headers)

    def grouped(result):
        rows=lib.available(FIELDS)
        groups=unique(rows)
        by_path={r['path']:r['hash'] for r in rows}
        found={}
        for item in result.results:
            digest=by_path.get(str(item.path))
            if digest and digest not in found:
                item.metadata['locations']=groups[digest]
                found[digest]=item
        result.results=list(found.values())
        result.count=len(found)
        return result

    @app.post(API+'/search')
    async def search(body:SearchRequest):
        service=lib.searcher()
        if body.mode=='semantic' and not service.text_embedding_service:
            raise HTTPException(409,'Install a semantic or multilingual model in AI Models.')
        return grouped(await service.search(body))

    @app.get(API+'/search/visual')
    async def visual(q:str=Query(min_length=1,max_length=500)):
        service=lib.searcher()
        if not service.image_embedding_service:
            raise HTTPException(409,'Install Visual AI in AI Models first.')
        return grouped(await service.search_visual_text(q,24,.25))

    @app.post(API+'/search/visual/image')
    async def similar(upload:UploadFile):
        service=lib.searcher()
        if not service.image_embedding_service:
            raise HTTPException(409,'Install Visual AI in AI Models first.')
        if not upload.size or upload.size>MAX:
            raise HTTPException(413,'Choose an image up to 25 MB.')
        with tempfile.TemporaryDirectory(dir=lib.root/'Temporary') as tmp:
            path=Path(tmp)/'query'
            path.write_bytes(await upload.read(MAX))
            return grouped(await service.search_visual_image(path,24,.6))

    if web:
        app.mount('/',StaticFiles(directory=web,html=True))
    return app


def main():
    logging.disable(logging.CRITICAL)
    # An anonymous stdin pipe carries the session key and closes with the shell.
    token=sys.stdin.readline().strip()
    if len(token)!=64:
        return
    root=Path(os.environ['LIFELENS_PROFILE'])
    appdir=Path(sys.executable).resolve().parent.parent
    lib=Library(root,appdir/'ocr/tesseract.exe')
    tempfile.tempdir=str(root/'Temporary')
    sock=socket.socket()
    sock.setsockopt(socket.SOL_SOCKET,socket.SO_EXCLUSIVEADDRUSE,1)
    sock.bind(('127.0.0.1',0))
    port=sock.getsockname()[1]
    app=build(lib,token,'127.0.0.1:'+str(port),appdir/'web')
    server=uvicorn.Server(uvicorn.Config(app,host='127.0.0.1',port=port,access_log=False,
        proxy_headers=False,log_config=None,ws='none',limit_concurrency=48,timeout_graceful_shutdown=3))
    def supervise():
        if os.name!='nt':
            sys.stdin.readline()
            server.should_exit=True
            return
        import ctypes
        import msvcrt
        from ctypes import wintypes
        kernel=ctypes.WinDLL('kernel32',use_last_error=True)
        kernel.GetFileType.argtypes=[wintypes.HANDLE]
        kernel.GetFileType.restype=wintypes.DWORD
        kernel.PeekNamedPipe.argtypes=[wintypes.HANDLE,wintypes.LPVOID,wintypes.DWORD,
                                       ctypes.POINTER(wintypes.DWORD),ctypes.POINTER(wintypes.DWORD),ctypes.POINTER(wintypes.DWORD)]
        kernel.PeekNamedPipe.restype=wintypes.BOOL
        handle=msvcrt.get_osfhandle(sys.stdin.fileno())
        if kernel.GetFileType(handle)!=3:
            sys.stdin.readline()
            server.should_exit=True
            return
        avail=wintypes.DWORD()
        stopped=threading.Event()
        # Poll non-blockingly so a pending synchronous ReadFile on stdin never
        # deadlocks Fortran/OpenBLAS DLL initialization inside scipy extensions.
        while not server.should_exit and not stopped.wait(0.2):
            if not kernel.PeekNamedPipe(handle,None,0,None,ctypes.byref(avail),None):
                break
            if avail.value:
                break
        server.should_exit=True
    threading.Thread(target=supervise,daemon=True).start()
    print(port,flush=True)
    server.run(sockets=[sock])


if __name__=='__main__':
    main()

