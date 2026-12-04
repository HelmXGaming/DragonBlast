#!/usr/bin/env python3
"""List the entries of one of the game's st_pack_*.afs archives with the names found inside each.

  afs_index.py <archive.afs> [text ...]    only entries whose names contain every given text (case-insensitive)

The game finds assets by entry index (the AFS name table is useless), so a mod that replaces an asset needs its
index. Every entry is an STPZ/0DCS-compressed STPK pack; the names come from the STPK header. Needs your own
extracted disc (tools/android/xdvdfs.py); nothing from the game is stored by this script.
"""
import importlib.util
import os
import re
import sys
from multiprocessing import Pool

spec = importlib.util.spec_from_file_location('ex', os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'renut', 'extract_rb2_shaders.py'))
ex = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ex)

NAME = re.compile(rb'[A-Za-z0-9_\-.]{4,60}\.[A-Za-z]{2,4}\x00')


def one(job):
    path, i, off, size = job
    with open(path, 'rb') as f:
        f.seek(off)
        raw = f.read(size)
    try:
        data = ex.dcs(raw) if raw[:4] in (b'STPZ', b'0DCS') else raw
    except ValueError:
        return i, off, size, ['<unreadable>']
    return i, off, size, [m.group(0)[:-1].decode() for m in NAME.finditer(data[:0x800])][:6]


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    path, needles = sys.argv[1], [a.lower() for a in sys.argv[2:]]
    entries = ex.afs_entries(path)
    with Pool() as pool:
        rows = pool.map(one, [(path, i, o, s) for i, (o, s) in enumerate(entries)], chunksize=16)
    for i, off, size, names in rows:
        text = ' '.join(names).lower()
        if all(n in text for n in needles):
            print(f'{i}\t{size}\t{", ".join(names)}')


if __name__ == '__main__':
    main()
