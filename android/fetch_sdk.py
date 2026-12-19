# -*- coding: utf-8 -*-
"""Chunked downloader for the Android SDK archives (network resets big transfers)."""
import os
import subprocess
import sys
import tempfile
import time
import zipfile

CURL = 'curl.exe'
ZIP_DIR = r'C:\Android\zips'
SDK = r'C:\Android\sdk'

TARGETS = [
    ('platform-34-ext7_r03.zip', 63180081, os.path.join(SDK, 'platforms', 'android-34')),
    ('build-tools_r34-windows.zip', 58253258, os.path.join(SDK, 'build-tools', '34.0.0')),
]

def fetch_chunk(url, start, end, total, attempts=14):
    want = end - start + 1
    for attempt in range(attempts):
        tmp = os.path.join(tempfile.gettempdir(), 'chunk_%d_%d.bin' % (start, attempt))
        if os.path.exists(tmp):
            os.remove(tmp)
        proc = subprocess.run([
            CURL, '-sS', '-o', tmp, '--ssl-no-revoke', '--http1.1',
            '--max-time', '300', '-r', '%d-%d' % (start, end),
            '-w', '%{http_code};%{size_download}', url,
        ], capture_output=True, text=True)
        meta = (proc.stdout or '').strip()
        code = meta.split(';')[0] if ';' in meta else '000'
        got = os.path.getsize(tmp) if os.path.exists(tmp) else 0
        if code == '206' and got == want:
            with open(tmp, 'rb') as handle:
                data = handle.read()
            os.remove(tmp)
            return data
        if code == '200' and got == total:
            with open(tmp, 'rb') as handle:
                data = handle.read()
            os.remove(tmp)
            return data
        if os.path.exists(tmp):
            os.remove(tmp)
        time.sleep(0.7)
    return None

def download(name, total, chunk=4 * 1024 * 1024):
    url = 'https://dl.google.com/android/repository/' + name
    dest = os.path.join(ZIP_DIR, name)
    if os.path.exists(dest) and os.path.getsize(dest) == total:
        print('already have', name, flush=True)
        return dest
    part = dest + '.part'
    with open(part, 'wb') as handle:
        offset = 0
        while offset < total:
            end = min(offset + chunk - 1, total - 1)
            data = fetch_chunk(url, offset, end, total)
            if data is None:
                print('FAILED at offset %d' % offset, flush=True)
                return None
            handle.write(data)
            offset += len(data)
            handle.flush()
            print('  %s %.1f%% (%d/%d)' % (name, 100.0 * offset / total, offset, total), flush=True)
    os.replace(part, dest)
    print('OK', name, flush=True)
    return dest

def install(zip_path, dest):
    if os.path.isdir(dest):
        import shutil
        shutil.rmtree(dest)
    os.makedirs(dest, exist_ok=True)
    with zipfile.ZipFile(zip_path) as archive:
        archive.extractall(dest)
    entries = [name for name in os.listdir(dest) if os.path.isdir(os.path.join(dest, name))]
    if len(entries) == 1 and not os.path.exists(os.path.join(dest, 'android.jar')):
        inner = os.path.join(dest, entries[0])
        for item in os.listdir(inner):
            import shutil as sh
            sh.move(os.path.join(inner, item), os.path.join(dest, item))
        os.rmdir(inner)
    print('installed', dest, '->', sorted(os.listdir(dest))[:6], flush=True)

os.makedirs(ZIP_DIR, exist_ok=True)
for name, size, dest in TARGETS:
    path = download(name, size)
    if path:
        install(path, dest)
print('--- verify ---')
for check in [
    os.path.join(SDK, 'platforms', 'android-34', 'android.jar'),
    os.path.join(SDK, 'build-tools', '34.0.0', 'aapt2.exe'),
    os.path.join(SDK, 'build-tools', '34.0.0', 'd8.bat'),
    os.path.join(SDK, 'build-tools', '34.0.0', 'apksigner.bat'),
    os.path.join(SDK, 'build-tools', '34.0.0', 'zipalign.exe'),
]:
    print(('OK  ' if os.path.exists(check) else 'MISSING ') + check, flush=True)