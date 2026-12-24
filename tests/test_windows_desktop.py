import hashlib
import tempfile
import time
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from desktop.library import Library
from desktop.manager import verify
from desktop.server import build

HOST='127.0.0.1:43771'
ORIGIN='http://'+HOST
TOKEN='a'*64


def session(lib):
    return TestClient(build(lib,TOKEN,HOST),base_url=ORIGIN,client=('127.0.0.1',40000),
                      headers={'X-LifeLens':TOKEN,'Origin':ORIGIN})


def until(check):
    for _ in range(100):
        if check():
            return
        time.sleep(.05)
    assert check()


@pytest.fixture
def chosen(tmp_path):
    # Windows' normal temporary directory is inside protected AppData.
    if 'appdata' not in str(tmp_path).lower():
        yield tmp_path
        return
    base=Path(__file__).resolve().parents[1]/'tmp'
    base.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=base) as directory:
        yield Path(directory)


def test_isolation_auth_and_revocation(chosen):
    tmp_path=chosen
    source=tmp_path/'documents'
    source.mkdir()
    note=source/'Synthetic Ω.txt'
    note.write_text('LENS_CANARY_74823 माझी सहल विज्ञान की किताबें',encoding='utf8')
    a=Library(tmp_path/'a',None)
    with session(a) as client:
        assert client.get('/api/v1/health',headers={'X-LifeLens':'wrong'}).status_code==403
        assert client.get('/api/v1/health',headers={'Origin':'https://example.org'}).status_code==403
        assert client.get('/api/v1/health',headers={'Host':'localhost'}).status_code==403
        assert client.get('/api/v1/desktop').json()['count']==0
        assert client.post('/api/v1/desktop',json={'action':'add','value':str(source)}).is_success
        until(lambda:len(a.available())==1)
        for query in ('LENS_CANARY_74823','माझी सहल','विज्ञान की किताबें'):
            for mode in ('exact','keyword'):
                assert client.post('/api/v1/search',json={'query':query,'mode':mode}).json()['count']==1
        assert client.get('/api/v1/files/preview',params={'path':str(note)}).content==note.read_bytes()
        assert client.post('/api/v1/desktop',json={'action':'reset'}).status_code==409
        assert client.post('/api/v1/desktop',json={'action':'complete'}).is_success
    with session(Library(tmp_path/'b',None)) as client:
        state=client.get('/api/v1/desktop').json()
        assert not state['folders'] and not state['complete'] and not state['saved']
        assert client.get('/api/v1/files/preview',params={'path':str(note)}).status_code==404
        assert client.get('/api/v1/files').json()['count']==0
        assert client.post('/api/v1/search',json={'query':'LENS_CANARY_74823'}).json()['count']==0
    c=Library(tmp_path/'a',None)
    with session(c) as client:
        until(lambda:c.progress['unchanged']==1)
        assert client.get('/api/v1/desktop').json()['complete']
        assert client.post('/api/v1/desktop',json={'action':'remove','value':str(source),'confirm':True}).is_success
        assert not c.available() and not c.sql('select * from files')
        assert client.get('/api/v1/files/preview',params={'path':str(note)}).status_code==404
        assert note.exists()


def test_changes_disconnect_and_duplicates(chosen):
    tmp_path=chosen
    a=Library(tmp_path/'root',None)
    source=tmp_path/'docs'
    source.mkdir()
    f=source/'Ledger.txt'
    f.write_text('DAX samples')
    with pytest.raises(ValueError):
        a.authorize(str(a.root))
    a.authorize(str(source))
    a.scan()
    uid=a.available()[0]['uid']
    moved=f.rename(source/'Renamed.txt')
    assert not a.lookup(str(f))
    a.scan()
    assert a.available()[0]['uid']==uid
    other=source/'Copy.txt'
    other.write_bytes(moved.read_bytes())
    a.scan()
    assert len({r['hash'] for r in a.available()})==1
    away=source.rename(tmp_path/'away')
    a.scan()
    assert len(a.sql('select * from files'))==2 and not a.available()
    away.rename(source)
    moved.unlink()
    other.write_text('new content')
    assert not a.available()
    a.scan()
    assert len(a.available())==1 and a.available()[0]['body']=='new content'
    a.revoke()
    assert other.exists() and not a.sql('select * from files')
    a.db.close()


def test_model_integrity(tmp_path):
    data=b'known synthetic bytes'
    spec={'files':{'weights':['',len(data),hashlib.sha256(data).hexdigest()]}}
    f=tmp_path/'weights'
    assert not verify(tmp_path,spec)
    f.write_bytes(data)
    assert verify(tmp_path,spec)
    f.write_bytes(b'x'*len(data))
    assert not verify(tmp_path,spec)


def test_incremental_modify_move_interrupt_and_clusters(chosen):
    tmp_path=chosen
    a=Library(tmp_path/'prof',None)
    try:
        source=tmp_path/'docs'
        sub=source/'nested'
        sub.mkdir(parents=True)
        f1=source/'Alpha.txt'
        f1.write_text('DAX alpha token',encoding='utf8')
        f2=source/'Beta.txt'
        f2.write_text('DAX beta token',encoding='utf8')
        a.authorize(str(source))
        a.scan()
        assert len(a.available())==2
        a.write('update files set saved=1 where path=?',(str(f1),))

        # Same-size rewrite must be detected (even on coarse-timestamp FAT32/exFAT).
        before=f1.read_text(encoding='utf8')
        after='DAX gamma token'
        assert len(before)==len(after)
        f1.write_text(after,encoding='utf8')
        a.scan()
        row=a.lookup(str(f1))
        assert row is not None and row['body']==after

        # Move across subfolders under the same authorized root (even if FAT32 changes st_ino).
        uid=row['uid']
        moved=f1.rename(sub/'AlphaMoved.txt')
        assert a.lookup(str(f1)) is None
        a.scan()
        row_moved=a.lookup(str(moved))
        assert row_moved is not None and row_moved['uid']==uid and row_moved['saved']==1
        assert a.sql('select count(*) from files where path=?',(str(f1),))[0][0]==0

        # Duplicate content grouping & clusters endpoint.
        dup=sub/'AlphaCopy.txt'
        dup.write_bytes(moved.read_bytes())
        a.scan()
        with session(a) as client:
            sr=client.post('/api/v1/search',json={'query':'DAX gamma','mode':'exact'}).json()
            assert sr['count']==1
            assert set(sr['results'][0]['metadata']['locations'])=={str(moved),str(dup)}
            cl=client.get('/api/v1/clusters').json()
            assert cl['count']==1 and cl['clusters'][0]['size']==2
            assert cl['clusters'][0]['source']=='SHA-256'

            # Deleting one duplicate immediately hides the stale path before next scan.
            dup.unlink()
            sr2=client.post('/api/v1/search',json={'query':'DAX gamma','mode':'exact'}).json()
            assert sr2['count']==1
            assert sr2['results'][0]['metadata']['locations']==[str(moved)]

        # Re-open after session lifespan closed the SQLite handle.
        a=Library(tmp_path/'prof',None)
        a.scan()
        assert a.sql('select count(*) from files where path=?',(str(dup),))[0][0]==0

        # Interrupted scan: cancelling mid-way leaves already indexed rows intact and does not
        # delete unvisited files from SQLite; resume indexes the new file without reprocessing unchanged ones.
        f3=source/'Gamma.txt'
        f3.write_text('DAX new gamma',encoding='utf8')
        a.cancelled=True
        a.scan()  # immediately exits at first current() check
        assert len(a.sql('select * from files'))==2  # Beta and AlphaMoved retained
        a.resume()
        a.scan()
        assert len(a.available())==3
        assert a.progress['unchanged']==2 and a.progress['documents']==1
    finally:
        a.db.close()


def test_videos_filename_only_and_hidden_skipped(chosen):
    import ctypes, os
    tmp_path=chosen
    a=Library(tmp_path/'prof',None)
    source=tmp_path/'media'
    hidden=source/'HiddenNotes'
    hidden.mkdir(parents=True)
    vid=source/'FamilyTrip_Goa_2026.mp4'
    vid.write_bytes(b'\x00\x00\x00\x18ftypmp42')
    secret=hidden/'secret_hidden.txt'
    secret.write_text('HIDDEN_SECRET_CANARY_9911',encoding='utf8')
    if os.name=='nt':
        ctypes.windll.kernel32.SetFileAttributesW(str(hidden),0x2)  # FILE_ATTRIBUTE_HIDDEN
    try:
        a.authorize(str(source))
        a.scan()
        with session(a) as client:
            if os.name=='nt':
                assert client.post('/api/v1/search',json={'query':'HIDDEN_SECRET_CANARY_9911','mode':'exact'}).json()['count']==0
            v=client.post('/api/v1/search',json={'query':'FamilyTrip_Goa_2026','mode':'exact'}).json()
            assert v['count']==1
            assert v['results'][0]['path'].endswith('FamilyTrip_Goa_2026.mp4')
            assert a.lookup(str(vid))['kind']=='video'
            assert a.lookup(str(vid))['body']==''
            assert client.post('/api/v1/desktop',json={'action':'cancel-models'}).is_success
    finally:
        if os.name=='nt':
            ctypes.windll.kernel32.SetFileAttributesW(str(hidden),0x80)  # restore normal
        a.db.close()

