import hashlib, os, pathlib, sqlite3, statistics, subprocess, sys, time, zipfile, secrets, shutil, tempfile
base=pathlib.Path(__file__).parent
w=pathlib.Path((base/'workdir.txt').read_text().strip())
binary=w/'source/sqlite3'
space=tempfile.TemporaryDirectory(prefix='fixture-',dir=w)
fixture=pathlib.Path(space.name)
guest=base.parent/'Perazim-Guest-89-Reflections-Private-QA.apk'
plain=fixture/'public-fixture.db'
encrypted=fixture/'local-encrypted-fixture.db'
key=secrets.token_hex(32)
def query(path,sql,read_only=False):
    flags=['-readonly'] if read_only else []
    return subprocess.run([str(binary),'-batch','-bail',*flags,str(path)],input=sql,encoding='utf8',
                          capture_output=True,timeout=90,cwd=w)
with zipfile.ZipFile(guest) as z,z.open('assets/database/perazim_database.db') as src,plain.open('xb') as out:
    shutil.copyfileobj(src,out)
def verify(out):
    assert out.returncode==0,out.stderr
    return out.stdout.splitlines()
enc=encrypted.as_posix().replace("'", "''")
verify(query(plain,f"""ATTACH DATABASE '{enc}' AS encrypted KEY "x'{key}'";
SELECT sqlcipher_export('encrypted');
PRAGMA encrypted.user_version=5;
DETACH DATABASE encrypted;"""))
assert encrypted.read_bytes()[:16]!=b'SQLite format 3\0'
def digest(path):
    with path.open('rb') as h:return hashlib.file_digest(h,'sha256').hexdigest()
before=digest(encrypted)
with sqlite3.connect(plain.as_uri()+'?mode=ro&immutable=1',uri=True) as db:
    assert db.execute('PRAGMA user_version').fetchone()==(5,)
print(f"Fedora SQLCipher 4.16.0 (not Android). Fresh encrypted copy of public seed only, {encrypted.stat().st_size:,} bytes.")
def session(size):
    opts=f'PRAGMA main.cache_size={size};' if size is not None else ''
    prefix=f"""PRAGMA key="x'{key}'"; PRAGMA cipher_version; {opts} PRAGMA main.cache_size;"""
    t=time.monotonic()
    rows=verify(query(encrypted,prefix+' PRAGMA integrity_check; PRAGMA user_version;',True))
    elapsed=time.monotonic()-t
    assert rows[-2:]==['ok','5'],rows
    reported=rows[-4:-2]
    assert len(reported)==2 and (size is None or reported[1]==str(size)),rows
    return elapsed,reported
results={None:[],-8192:[],-16384:[],-32768:[]}
for order in ((None,-16384,-8192,-32768),(-32768,-8192,-16384,None),(-8192,None,-32768,-16384)):
    for size in order:
        elapsed,config=session(size)
        results[size].append(elapsed)
        print(f'requested={size}; cipher={config[0]}; reported_cache={config[1]}; full_integrity_and_schema={elapsed:.3f}s',flush=True)
for size,samples in results.items():print(f'{size}: median {statistics.median(samples):.3f}s')
out=query(encrypted,'PRAGMA key="x\''+'0'*64+'\'"; PRAGMA integrity_check;',True)
assert out.returncode!=0 and 'not a database' in out.stderr.lower() and out.stdout.splitlines() in ([],['ok']), (out.returncode, out.stderr)
assert before==digest(encrypted)
print('PASS: full integrity and schema check every run; wrong key refused; encrypted bytes unchanged.',flush=True)
space.cleanup()
