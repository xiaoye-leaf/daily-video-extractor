# -*- coding: utf-8 -*-
"""Insert classes.dex into an unsigned APK produced by aapt2 link."""
import sys
import zipfile

apk = sys.argv[1]
dex = sys.argv[2]
with zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as archive:
    archive.write(dex, 'classes.dex')
print('added classes.dex ->', apk)