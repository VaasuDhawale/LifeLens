"""Only immutable, manifest-pinned data is accepted. No archive or remote code loader."""
import hashlib
import json
import os
import shutil
import threading
import urllib.request
from pathlib import Path
from tempfile import TemporaryDirectory
from uuid import uuid4

import certifi
import ssl

from services.image_embedding import CLIPImageEmbeddingService, CLIPImageEmbeddingConfig
from services.text_embedding import SentenceBERTTextEmbeddingService, SentenceBERTTextEmbeddingConfig
from services.ocr import OCRConfig, OCRService

CATALOG = json.loads(Path(__file__).with_name('catalog.json').read_text(encoding='utf-8-sig'))
LANGS = ('eng', 'hin', 'mar')


def verify(folder, spec):
    for name, (_, size, expected) in spec['files'].items():
        path = folder/name
        if not path.is_file() or path.stat().st_size != size:
            return False
        with path.open('rb') as stream:
            if hashlib.file_digest(stream, 'sha256').hexdigest() != expected:
                return False
    return True


class HTTPS(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, url):
        if not url.startswith('https://'):
            raise ValueError('Insecure redirect')
        return super().redirect_request(req, fp, code, msg, headers, url)


class Manager:
    def __init__(self, root, engine, changed):
        self.base = root/'Models'
        self.engine = engine
        self.changed = changed
        self.lock = threading.RLock()
        self.active = {}
        self.jobs = {}
        self.ready = threading.Event()
        self.services = {}
        self.stop = threading.Event()
        self.serial = threading.Semaphore(1)
        self.catalog = CATALOG
        for key, spec in self.catalog.items():
            self.jobs[key] = dict(status='Not installed', done=0, installed=False,
                                  version=spec['version'][:12], size=sum(x[1] for x in spec['files'].values()))

    def recover(self):
        try:
            for key in self.catalog:
                pointer = self.base/key/'active'
                if not pointer.exists():
                    continue
                job = self.jobs[key]
                job['status'] = 'Verifying'
                try:
                    name = pointer.read_text('ascii')
                    if len(name) != 32 or not name.isalnum():
                        raise ValueError
                    folder = pointer.parent/name
                    check = folder
                    if key in ('text','multilingual'):
                        check = folder/('multilingual-e5-small' if key=='multilingual' else 'all-MiniLM-L6-v2')
                    if not verify(check, self.catalog[key]):
                        raise ValueError
                    self.activate(key, folder)
                except (OSError, ValueError):
                    job['status'] = 'Repair needed'
        finally:
            self.ready.set()

    def activate(self, key, folder):
        with self.lock:
            if key in LANGS:
                dest = self.base/'tessdata'
                dest.mkdir(exist_ok=True)
                tmp = dest/(key+'.part')
                shutil.copyfile(folder/(key+'.traineddata'), tmp)
                tmp.replace(dest/(key+'.traineddata'))
            self.active[key] = folder
            self.services.pop(key, None)
            job = self.jobs[key]
            job.update(status='Offline ready', done=job['size'], installed=True)

    def profile(self):
        with self.lock:
            return {key: self.jobs[key]['version'] for key in sorted(self.active)}

    def service(self, key):
        with self.lock:
            if key == 'ocr':
                langs = '+'.join(k for k in LANGS if k in self.active)
                if not langs:
                    return None
                os.environ['TESSDATA_PREFIX'] = str(self.base/'tessdata')
                return OCRService(OCRConfig(language=langs, tesseract_cmd=str(self.engine)))
            if key not in self.active:
                return None
            if key not in self.services:
                path = self.active[key]
                if key == 'visual':
                    service = CLIPImageEmbeddingService(CLIPImageEmbeddingConfig(
                        pretrained=str(path/'open_clip_model.safetensors'), device='cpu'))
                else:
                    model = path/('multilingual-e5-small' if key == 'multilingual' else 'all-MiniLM-L6-v2')
                    service = SentenceBERTTextEmbeddingService(SentenceBERTTextEmbeddingConfig(
                        model_name=str(model), device='cpu', batch_size=4))
                self.services[key] = service
            return self.services[key]

    def action(self, key, action, offline=None):
        if key not in self.jobs or not self.ready.is_set():
            raise ValueError('Model inventory is not ready.')
        with self.lock:
            job = self.jobs[key]
            busy = job['status'] in ('Queued','Downloading','Paused','Cancelling','Verifying')
            if action in ('Pause','Resume','Cancel') and busy:
                if job['status'] == 'Cancelling':
                    return
                job['status'] = {'Pause':'Paused','Resume':'Downloading','Cancel':'Cancelling'}[action]
                return
            if busy:
                raise ValueError('Wait for the current download.')
            folder = self.base/key
            if action == 'Uninstall':
                (folder/'active').unlink(missing_ok=True)
                self.active.pop(key, None)
                self.services.pop(key, None)
                if key in LANGS:
                    (self.base/'tessdata'/(key+'.traineddata')).unlink(missing_ok=True)
                # Only remove managed versions created by this manager.
                for item in folder.glob('*'):
                    if item.is_dir() and len(item.name)==32 and all(c in '0123456789abcdef' for c in item.name):
                        shutil.rmtree(item)
                job.update(status='Not installed', done=0, installed=False)
                self.changed()
                return
            if action not in ('Install','Repair','Update','Retry','Import'):
                raise ValueError('Unknown model command.')
            if action == 'Import' and not offline:
                raise ValueError('Select a verified model folder.')
            if shutil.disk_usage(self.base).free < job['size'] * 2:
                raise ValueError('Free more disk space before installing.')
            job.update(status='Queued',done=0)
            threading.Thread(target=self.install, args=(key, offline),daemon=True).start()

    def checkpoint(self, job):
        while job['status']=='Paused' and not self.stop.wait(.2):
            pass
        if self.stop.is_set() or job['status']=='Cancelling':
            raise InterruptedError

    def install(self, key, offline):
        job = self.jobs[key]
        spec = self.catalog[key]
        try:
            with self.serial:
                self.checkpoint(job)
                job['status']='Downloading'
                folder = self.base/key
                folder.mkdir(exist_ok=True)
                opener = urllib.request.build_opener(HTTPS(), urllib.request.HTTPSHandler(
                    context=ssl.create_default_context(cafile=certifi.where())))
                with TemporaryDirectory(dir=folder) as stage:
                    payload = Path(stage)/'payload'
                    for name,(url,size,checksum) in spec['files'].items():
                        self.checkpoint(job)
                        out = payload/name
                        out.parent.mkdir(parents=True,exist_ok=True)
                        src = (Path(offline)/name).open('rb') if offline else opener.open(url,timeout=40)
                        with src, out.open('xb') as dst:
                            digest = hashlib.sha256()
                            while block := src.read(256*1024):
                                self.checkpoint(job)
                                if dst.tell()+len(block)>size:
                                    raise ValueError
                                dst.write(block)
                                digest.update(block)
                                job['done'] += len(block)
                            if dst.tell()!=size or digest.hexdigest()!=checksum:
                                raise ValueError
                    self.checkpoint(job)
                    name = uuid4().hex
                    target = folder/name
                    target.mkdir()
                    if key in ('text','multilingual'):
                        sub = 'multilingual-e5-small' if key=='multilingual' else 'all-MiniLM-L6-v2'
                        payload.rename(target/sub)
                    else:
                        target.rmdir()
                        payload.rename(target)
                    pointer = folder/'next'
                    pointer.write_text(name, encoding='ascii')
                    self.activate(key,target)
                    pointer.replace(folder/'active')
                    for item in folder.glob('*'):
                        if item.is_dir() and item.name!=name and len(item.name)==32 and all(c in '0123456789abcdef' for c in item.name):
                            shutil.rmtree(item,ignore_errors=True)
                    self.changed()
        except InterruptedError:
            job['status']='Cancelled'
        except Exception:
            job['status']='Verification or transfer failed'

