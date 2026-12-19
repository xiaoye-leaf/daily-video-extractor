# -*- coding: utf-8 -*-
"""Resume the build-tools archive download from the existing .part file."""
import os, subprocess, tempfile, time

CURL = 'curl.exe'
URL = 'https://dl.google.com/android/repository/build-tools_r34-windows.zip'
TOTAL = 58253258
DEST = r'C:\Android\zips\build-tools_r34-windows.zip'
PART = DEST + '.part'

def fetch_chunk(url, start, end, total, attempts=30):
    want = end - start + 1
    for attempt in range(attempts):
        tmp = os.path.join(tempfile.gettempdir(), 'c_%d_%d.bin' % (start, attempt % 3))
        if os.path.exists(tmp):
            os.remove(tmp)
        subprocess.run([CURL, '-sS', '-o', tmp, '--ssl-no-revoke', '--http1.1',
                        '--max-time', '300', '-r', '%d-%d' % (start, end),
                        '-w', '', url], capture_output=True, text=True)
        got = os.path.getsize(tmp) if os.path.exists(tmp) else 0
        if got == want:
            with open(tmp, 'rb') as handle:
                data = handle.read()
            os.remove(tmp)
            return data
        if os.path.exists(tmp):
            os.remove(tmp)
        time.sleep(1.0)
    return None

offset = os.path.getsize(PART) if os.path.exists(PART) else 0
print('resume from', offset, 'of', TOTAL, flush=True)
chunk = 2 * 1024 * 1024
with open(PART, 'ab') as handle:
    while offset < TOTAL:
        end = min(offset + chunk - 1, TOTAL - 1)
        data = fetch_chunk(URL, offset, end, TOTAL)
        if data is None:
            print('FAILED at', offset, flush=True)
            raise SystemExit(1)
        handle.write(data)
        offset += len(data)
        handle.flush()
        print('  %.1f%% (%d/%d)' % (100.0 * offset / TOTAL, offset, TOTAL), flush=True)
os.replace(PART, DEST)
print('downloaded', os.path.getsize(DEST), flush=True)

import zipfile, shutil
target = r'C:\Android\sdk\build-tools\34.0.0'
if os.path.isdir(target):
    shutil.rmtree(target)
os.makedirs(target, exist_ok=True)
with zipfile.ZipFile(DEST) as archive:
    archive.extractall(target)
entries = [n for n in os.listdir(target) if os.path.isdir(os.path.join(target, n))]
if len(entries) == 1 and not os.path.exists(os.path.join(target, 'aapt2.exe')):
    inner = os.path.join(target, entries[0])
    for item in os.listdir(inner):
        shutil.move(os.path.join(inner, item), os.path.join(target, item))
    os.rmdir(inner)
for check in ['aapt2.exe', 'd8.bat', 'apksigner.bat', 'zipalign.exe', 'lib']:
    path = os.path.join(target, check)
    print(('OK  ' if os.path.exists(path) else 'MISSING ') + path, flush=True)