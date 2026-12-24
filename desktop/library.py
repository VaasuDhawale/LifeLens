"""One SQLite transaction per changed file, including its vector chunks."""
import ctypes
import hashlib
import json
from functools import lru_cache
import os
import sqlite3
import stat
import threading
from pathlib import Path
from uuid import uuid4

import faiss
import numpy as np

from desktop.manager import Manager, LANGS
from services.indexing import (detect_file_type, extract_plain_text, extract_pdf_text,
                               extract_docx_text, split_text_chunks)
from services.search_service import SearchService

BLOCKED = {'.git','.ssh','.aws','.env','.gnupg','.codex','.venv','.gradle','.android',
           '.vscode','.idea','node_modules','__pycache__','venv','$recycle.bin','appdata',
           'windows','program files','program files (x86)','programdata','system volume information',
           'lifelens-recovery','lifelens-build','test_data','storage','database'}
MAX_BYTES = 50 * 1024 * 1024
SCHEMA = """
PRAGMA secure_delete=ON;
PRAGMA foreign_keys=ON;
PRAGMA trusted_schema=OFF;
CREATE TABLE IF NOT EXISTS roots(path TEXT PRIMARY KEY, volume TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS prefs(key TEXT PRIMARY KEY,value TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS files(
 path TEXT PRIMARY KEY, root TEXT REFERENCES roots(path) ON DELETE CASCADE,
 uid TEXT, identity TEXT, size INTEGER, mtime INTEGER, hash TEXT, kind TEXT,
 body TEXT, ocr INTEGER, profile TEXT, embedding BLOB, picture BLOB, saved INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS content ON files(hash,kind);
CREATE INDEX IF NOT EXISTS identities ON files(identity);
CREATE INDEX IF NOT EXISTS folders ON files(root);
"""


def safe(path):
    if not path.is_absolute() or path.drive.startswith('\\') or '..' in path.parts:
        return False
    try:
        if os.name == 'nt' and ctypes.windll.kernel32.GetDriveTypeW(path.anchor) not in (2,3):
            return False
        for item in (*reversed(path.parents),path):
            if item.name.lower() in BLOCKED or item.name.lower().startswith('.env') or ':' in item.name:
                return False
            info = item.lstat()
            attrs = getattr(info,'st_file_attributes',0)
            if stat.S_ISLNK(info.st_mode) or attrs & (
                    stat.FILE_ATTRIBUTE_REPARSE_POINT | 0x1000 | 0x40000 | 0x400000):
                return False
            # Skip hidden (0x2) and system (0x4) entries below the drive root.
            if os.name == 'nt' and item != item.parent and attrs & (0x2 | 0x4):
                return False
        return True
    except (OSError,ValueError):
        return False


def volume(path):
    if os.name != 'nt':
        return str(path.stat().st_dev)
    serial = ctypes.c_ulong()
    if not ctypes.windll.kernel32.GetVolumeInformationW(path.anchor,None,0,ctypes.byref(serial),None,None,None,0):
        raise OSError
    return str(serial.value)


@lru_cache(maxsize=32)
def coarse(anchor):
    if os.name!='nt':
        return False
    fs=ctypes.create_unicode_buffer(64)
    ctypes.windll.kernel32.GetVolumeInformationW(anchor,None,0,None,None,None,fs,64)
    return fs.value.upper() not in ('NTFS','REFS')


def matches(path, row):
    if fingerprint(path)!=(row['identity'],row['size'],row['mtime']):
        return False
    if coarse(path.anchor):
        with path.open('rb') as stream:
            return hashlib.file_digest(stream,'sha256').hexdigest()==row['hash']
    return True


def fingerprint(path):
    s = path.stat(follow_symlinks=False)
    return str(s.st_dev)+'/'+str(s.st_ino), s.st_size, s.st_mtime_ns


def counters():
    return dict(discovered=0,processed=0,documents=0,photos=0,ocr=0,skipped=0,failed=0,unchanged=0)


class Library:
    def __init__(self, root, engine):
        self.root = root
        for folder in 'Database VectorIndexes Models Thumbnails Cache Logs Configuration Temporary Backups'.split():
            (root/folder).mkdir(parents=True,exist_ok=True)
        self.dbfile = root/'Database/library.sqlite'
        self.db = sqlite3.connect(self.dbfile,check_same_thread=False)
        self.db.row_factory = sqlite3.Row
        self.db.executescript(SCHEMA)
        if self.db.execute('pragma quick_check').fetchone()[0]!='ok':
            raise RuntimeError('Library integrity check failed')
        self.lock = threading.RLock()
        self.wake, self.stop = threading.Event(), threading.Event()
        self.paused = self.cancelled = False
        self.state = 'idle'
        self.progress = counters()
        self.generation = 0
        self.manager = Manager(root,engine,self.wake.set)
        self.worker = threading.Thread(target=self.loop,daemon=True)

    def sql(self, statement, params=()):
        with self.lock:
            return self.db.execute(statement,params).fetchall()

    def write(self, statement, params=()):
        with self.lock, self.db:
            self.db.execute(statement,params)

    def folders(self):
        return {Path(r['path']):r['volume'] for r in self.sql('select * from roots')}

    def allowed(self, path):
        return safe(path) and not path.is_relative_to(self.root) and not path.is_relative_to(Path(__file__).resolve().parent)

    def authorize(self, value):
        p=Path(value)
        if not self.allowed(p) or not p.is_dir() or (p==Path(p.anchor) and (
                os.name!='nt' or ctypes.windll.kernel32.GetDriveTypeW(p.anchor)!=2)):
            raise ValueError('Choose an accessible local folder outside protected directories.')
        with self.lock:
            if any(p.is_relative_to(q) or q.is_relative_to(p) for q in self.folders()):
                raise ValueError('This folder overlaps an existing selection.')
            self.write('insert into roots values (?,?)',(str(p),volume(p)))
            self.resume()

    def authorize_all_drives(self):
        if os.name!='nt':
            raise ValueError('Drive discovery is supported on Windows only.')
        added=0
        with self.lock:
            existing=list(self.folders().keys())
            for drive in os.listdrives():
                if ctypes.windll.kernel32.GetDriveTypeW(drive) not in (2,3):
                    continue
                p=Path(drive)
                if not p.is_dir():
                    continue
                if any(p.is_relative_to(q) or q.is_relative_to(p) for q in existing):
                    continue
                try:
                    self.write('insert into roots values (?,?)',(str(p),volume(p)))
                    existing.append(p)
                    added+=1
                except OSError:
                    continue
            if added:
                self.resume()
        return added

    def revoke(self, path=None):
        with self.lock:
            self.generation+=1
            if path is None:
                self.cancelled=True
                self.write('delete from files')
                self.write("insert or replace into prefs values ('stopped','yes')")
                self.progress=counters()
            else:
                self.write('delete from roots where path=?',(path,))
                self.wake.set()

    def resume(self):
        self.write("delete from prefs where key='stopped'")
        self.paused=self.cancelled=False
        self.wake.set()

    def online(self, p, serial):
        try:
            return self.allowed(p) and p.is_dir() and volume(p)==serial
        except OSError:
            return False

    def live(self, row):
        path = Path(row['path'])
        try:
            return self.allowed(path) and matches(path,row)
        except OSError:
            return False

    def available(self, columns='*'):
        online={str(p) for p,v in self.folders().items() if self.online(p,v)}
        return [r for r in self.sql('select '+columns+' from files order by path')
                if r['root'] in online and self.live(r)]

    def lookup(self, path):
        records=self.sql('select * from files where path=?',(path,))
        if records:
            row=records[0]
            root=Path(row['root'])
            if (serial:=self.folders().get(root)) and Path(path).is_relative_to(root) and self.online(root,serial) and self.live(row):
                return row
        return None

    def loop(self):
        self.manager.recover()
        self.cancelled=bool(self.sql("select 1 from prefs where key='stopped'"))
        self.wake.set()
        while not self.stop.is_set():
            self.wake.wait(60)
            self.wake.clear()
            if self.cancelled or self.stop.is_set():
                continue
            try:
                self.scan()
            except Exception:
                self.state='error'

    def current(self, generation):
        while self.paused and generation==self.generation and not self.cancelled and not self.stop.wait(.2):
            self.state='paused'
        if self.cancelled or generation!=self.generation or self.stop.is_set():
            return False
        self.state='running'
        return True

    def scan(self):
        self.state='running'
        generation=self.generation
        self.progress=progress=counters()
        try:
            for root,serial in self.folders().items():
                if not self.online(root,serial):
                    continue
                old={r['path']:r for r in self.sql(
                    'select path,identity,size,mtime,kind,profile,ocr,hash from files where root=?',(str(root),))}
                for parent,dirs,names in os.walk(root):
                    if not self.current(generation):
                        return
                    parent=Path(parent)
                    dirs[:]=[d for d in dirs if self.allowed(parent/d)]
                    for name in names:
                        if not self.current(generation):
                            return
                        path=parent/name
                        progress['discovered']+=1
                        prev=old.pop(str(path),None)
                        try:
                            if not self.allowed(path) or not path.is_file():
                                progress['skipped']+=1
                                continue
                            kind=detect_file_type(path)
                            if not kind and path.suffix.lower() not in {'.mp4','.avi','.mov','.mkv','.webm','.xlsx','.pptx','.doc','.xls'}:
                                progress['skipped']+=1
                                continue
                            kind=kind.value if kind else ('video' if path.suffix.lower() in {'.mp4','.avi','.mov','.mkv','.webm'} else 'other')
                            sig=fingerprint(path)
                            profile=json.dumps(self.manager.profile(),sort_keys=True)
                            if prev and matches(path,prev) and prev['profile']==profile:
                                progress['unchanged']+=1
                                continue
                            if sig[1]>MAX_BYTES:
                                progress['skipped']+=1
                                continue
                            self.process(root,path,kind,sig,profile,generation,progress)
                        except Exception:
                            progress['failed']+=1
                        finally:
                            progress['processed']+=1
                if self.online(root,serial) and self.current(generation):
                    for missing in old:
                        try:
                            Path(missing).lstat()
                        except FileNotFoundError:
                            self.write('delete from files where path=?',(missing,))
                        except OSError:
                            pass
        finally:
            self.state='idle'

    def process(self, root, path, kind, sig, profile, generation, progress):
        with path.open('rb') as src:
            digest=hashlib.file_digest(src,'sha256').hexdigest()
        previous=self.sql('select * from files where hash=? and kind=? order by profile=? desc limit 1',
                          (digest,kind,profile))
        last=previous[0] if previous else None
        old=json.loads(last['profile']) if last else {}
        active=json.loads(profile)
        ocr=bool(last and last['ocr'])
        if last and all(old.get(k)==active.get(k) for k in LANGS):
            body=last['body']
        else:
            body=''
            ocr=False
            if kind in ('pdf','text','docx'):
                body={'pdf':extract_pdf_text,'text':extract_plain_text,'docx':extract_docx_text}[kind](path)[:500000]
            if kind in ('pdf','image') and not body.strip() and (reader:=self.manager.service('ocr')):
                body=(reader.extract_text_from_image(path) if kind=='image' else reader.extract_text_from_pdf(path))[:500000]
                ocr=bool(body)
                progress['ocr']+=1
        encoder='multilingual' if 'multilingual' in active else 'text'
        embedding=picture=None
        if body.strip() and encoder in active:
            if last and old.get(encoder)==active[encoder] and ('multilingual' in old)==('multilingual' in active) and last['body']==body:
                embedding=last['embedding']
            else:
                vectors=self.manager.service(encoder).embed_texts(split_text_chunks(body,850,150)[:128])
                embedding=np.asarray(vectors,dtype='float32').tobytes()
        if kind=='image' and 'visual' in active:
            if last and old.get('visual')==active['visual']:
                picture=last['picture']
            else:
                picture=np.asarray(self.manager.service('visual').embed_image(path),dtype='float32').tobytes()
        with self.lock:
            if self.cancelled or self.stop.is_set() or generation!=self.generation or not self.allowed(path) or fingerprint(path)!=sig or root not in self.folders():
                return
            identity=self.sql('select uid,saved,path from files where identity=? and hash=?',(sig[0],digest))
            same=next((r for r in identity if r['path']==str(path) or not Path(r['path']).exists()),None)
            if not same:
                # Preserve identity/bookmark for in-place edits at the same path.
                same=next(iter(self.sql('select uid,saved,path from files where path=?',(str(path),))),None)
            if not same:
                # On FAT32/exFAT, moving a file across folders can change st_ino.
                same=next((r for r in self.sql('select uid,saved,path from files where root=? and hash=? and kind=?',(str(root),digest,kind))
                           if r['path']==str(path) or not Path(r['path']).exists()),None)
            uid,saved=(same['uid'],same['saved']) if same else (uuid4().hex,0)
            self.write('insert or replace into files values (?,?,?,?,?,?,?,?,?,?,?,?,?,?)',
                       (str(path),str(root),uid,*sig,digest,kind,body,ocr,profile,embedding,picture,saved))
            if kind in ('pdf','docx','text','image'):
                progress['photos' if kind=='image' else 'documents']+=1

    def searcher(self):
        rows=self.available()
        profile=self.manager.profile()
        key='multilingual' if 'multilingual' in profile else 'text'
        return SearchService(self.manager.service(key),self.manager.service('visual'),
                             Store(rows,'embedding',384,profile,key),Store(rows,'picture',512,profile,'visual'))


class Store:
    """Adapter for the existing hybrid ranker. SQLite stores vectors alongside metadata."""
    def __init__(self,rows,field,dimension,profile,key):
        self.rows,self.field,self.dimension=rows,field,dimension
        self.vectors=[r for r in rows if r[field] and key in profile and
                      json.loads(r['profile']).get(key)==profile[key] and
                      (key!='text' or 'multilingual' not in json.loads(r['profile']))]
        self.total_vectors=len(self.vectors)

    def reload(self):
        # A request owns an immutable selection of rows.
        pass

    @staticmethod
    def record(row):
        return dict(file_path=row['path'],file_name=Path(row['path']).name,file_type=row['kind'],
                    metadata=dict(searchable_text=row['body'],content_source='ocr' if row['ocr'] else 'local'))

    def list_metadata(self):
        return (self.record(r) for r in self.rows if (r['kind']=='image')==(self.field=='picture'))

    def search_vector(self, query, limit, filters=None, unique_files=True):
        index=faiss.IndexFlatIP(self.dimension)
        lookup=[]
        for row in self.vectors:
            if filters and row['kind'] not in filters:
                continue
            array=np.frombuffer(row[self.field],dtype='float32').reshape(-1,self.dimension)
            index.add(array)
            lookup.extend([row]*len(array))
        if not lookup:
            return []
        scores,ids=index.search(np.array([query],dtype='float32'),len(lookup))
        results={}
        for score,i in zip(scores[0],ids[0]):
            row=lookup[i]
            results.setdefault(row['path'],dict(self.record(row),id=int(i),score=float(score)))
            if len(results)>=limit:
                break
        return list(results.values())

