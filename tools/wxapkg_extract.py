# -*- coding: utf-8 -*-
"""WeChat 4.x applet (.wxapkg / V1MMWX) decoder + extractor.

The container is a 6-byte magic followed by the whole package xored with a
single byte: ord(appid[-2]). After decoding, the index starts at 1024:

    [flag:1][count:1] then count times [nameLen:4 BE][name][offset:4 BE][size:4 BE]
    file bytes live at plain[offset+1 : offset+1+size]

Usage:
    python tools/wxapkg_extract.py <packages_dir> <appid> <out_dir>
    python tools/wxapkg_extract.py --file <a.wxapkg> <appid> <out_dir>
"""
import os
import struct
import sys


def decode(blob, appid):
    body = blob[6:] if blob[:6] == b"V1MMWX" else blob
    key = ord(appid[-2]) if len(appid) >= 2 else 0x66
    return bytes(b ^ key for b in body)


def carve_index(plain, start=1024):
    """Walk the index until the entries stop looking like entries."""
    entries = []
    cursor = start
    while cursor + 13 < len(plain):
        name_len = struct.unpack(">I", plain[cursor:cursor + 4])[0]
        if 3 <= name_len <= 300 and plain[cursor + 4:cursor + 5] == b"/":
            name = plain[cursor + 4:cursor + 4 + name_len].decode("utf-8", "replace")
            offset = struct.unpack(
                ">I", plain[cursor + 4 + name_len:cursor + 8 + name_len]
            )[0]
            size = struct.unpack(
                ">I", plain[cursor + 8 + name_len:cursor + 12 + name_len]
            )[0]
            if offset + size <= len(plain) and size > 0:
                entries.append((name, offset, size))
                cursor += 12 + name_len
                continue
        cursor += 1
    return entries


def extract_file(path, appid, out_dir):
    plain = decode(open(path, "rb").read(), appid)
    entries = carve_index(plain)
    written = 0
    for name, offset, size in entries:
        data = plain[offset + 1:offset + 1 + size]
        target = os.path.join(out_dir, name.lstrip("/"))
        folder = os.path.dirname(target)
        if folder and not os.path.isdir(folder):
            os.makedirs(folder, exist_ok=True)
        with open(target, "wb") as handle:
            handle.write(data)
        written += 1
    return written, entries


def extract_app(appid, packages_dir, out_dir):
    app_dir = os.path.join(packages_dir, appid)
    total = 0
    for version in sorted(os.listdir(app_dir)):
        version_dir = os.path.join(app_dir, version)
        for name in sorted(os.listdir(version_dir)):
            if not name.endswith(".wxapkg"):
                continue
            target = os.path.join(out_dir, version, os.path.splitext(name)[0])
            count, entries = extract_file(
                os.path.join(version_dir, name), appid, target
            )
            print("  %-44s %4d files" % (name, count))
            total += count
    return total


def main(argv):
    if not argv:
        print(__doc__)
        return 2
    if argv[0] == "--file":
        _, path, appid, out_dir = argv
        count, entries = extract_file(path, appid, out_dir)
        print("%d files -> %s" % (count, out_dir))
        for name, offset, size in entries[:10]:
            print("   %-52s %8d" % (name, size))
        return 0
    if len(argv) != 3:
        print(__doc__)
        return 2
    packages_dir, appid, out_dir = argv
    total = extract_app(appid, packages_dir, out_dir)
    print("total", total)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))