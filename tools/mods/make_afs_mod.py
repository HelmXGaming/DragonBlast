#!/usr/bin/env python3
"""Pack replacement entries into a Dragon Blast mod (.zip) for the launcher's Mods tab.

  make_afs_mod.py <out.zip> --name NAME [--author A] [--version V] [--description D]
                  [--wrap] --pack <archive name> <index>=<file> [<index>=<file> ...] [--pack ...]

Each <file> must be the raw entry as it sits in the archive (STPZ/0DCS or STPK), like the .zpak files of the PC
mods. The mod stores it as afs/<archive>/<index>.bin; the engine (SDK patch 0050) points that slot of the
archive at it when the game starts.
--wrap turns raw STPK files (like the Daima .zpak) into the STPZ/0DCS form the game's entries use, with stored
chunks, in case the loader will not take a raw STPK in a compressed slot. Find indices with afs_index.py, e.g.
  afs_index.py game/data/X360/st_pack_battle_character_pt_x360.afs 071_vegeta_6
"""
import json
import struct
import sys
import zipfile

CHUNK = 15360  # decompressed bytes per chunk in the game's own STPZ files


def wrap_stpz(raw):
    """Raw STPK -> STPZ/0DCS made only of stored (0RCS) chunks, laid out like the game's own entries:
    16-byte STPZ header (the STPK header with the magic changed), 0DCS header (size, compressed size, chunk
    size), then 16-byte chunk headers (magic, size, chunk length, 0). Nothing is compressed."""
    if raw[:4] != b'STPK':
        sys.exit('--wrap needs a raw STPK file')
    body = bytearray()
    for i in range(0, len(raw), CHUNK):
        part = raw[i:i + CHUNK]
        body += b'0RCS' + struct.pack('<II', len(part), 16 + len(part)) + b'\0\0\0\0' + part
    dcs = b'0DCS' + struct.pack('<III', len(raw), 16 + len(body), CHUNK)
    return b'STPZ' + raw[4:16] + dcs + bytes(body)


def main():
    a = sys.argv[1:]
    if not a or a[0].startswith('-'):
        sys.exit(__doc__)
    out, a = a[0], a[1:]
    meta = {'format': 'dragonblast-afs', 'format_version': 1, 'name': '', 'author': '', 'version': '', 'description': ''}
    pack, items, wrap = None, [], False
    i = 0
    while i < len(a):
        if a[i] in ('--name', '--author', '--version', '--description') and i + 1 < len(a):
            meta[a[i][2:]] = a[i + 1]
            i += 2
        elif a[i] == '--wrap':
            wrap = True
            i += 1
        elif a[i] == '--pack' and i + 1 < len(a):
            pack = a[i + 1]
            i += 2
        elif '=' in a[i] and pack:
            idx, path = a[i].split('=', 1)
            if not idx.isdigit():
                sys.exit(f'bad index: {idx}')
            items.append((pack, int(idx), path))
            i += 1
        else:
            sys.exit(f'unexpected argument: {a[i]}')
    if not meta['name'] or not items:
        sys.exit('need --name and at least one --pack <archive> <index>=<file>')
    seen = set()
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_STORED) as z:
        z.writestr('mod.json', json.dumps(meta, indent=2))
        for pk, idx, path in items:
            if (pk, idx) in seen:
                sys.exit(f'entry {idx} of {pk} given twice')
            seen.add((pk, idx))
            if wrap:
                with open(path, 'rb') as f:
                    z.writestr(f'afs/{pk}/{idx}.bin', wrap_stpz(f.read()))
            else:
                z.write(path, f'afs/{pk}/{idx}.bin')
    print(f'{out}: {len(items)} entr(ies)')


if __name__ == '__main__':
    main()
