#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
# Compares a release APK with one built from this source.
# Every file inside the two APKs must match, apart from the signature
# files in META-INF/, which only the original signing key can make.
#
# assets/dexopt/baseline.prof and .profm are start-up hints for Android,
# stored compressed. The same hints compress to different bytes on computers
# with different versions of zlib, so for these two the header and the
# unpacked contents are compared. They must match exactly too.
import sys,zipfile,hashlib,struct,zlib
HINTS=('assets/dexopt/baseline.prof','assets/dexopt/baseline.profm')
def unpacked(name,data):
  # magic(4) version(4) number of dex files(1 or 2) unpacked size(4) packed size(4) packed data
  if data[:4] not in (b'pro\0',b'prm\0'): raise ValueError(name+' has an unknown format')
  for count in (1,2):
    at=8+count
    size,packed=struct.unpack_from('<II',data,at)
    if at+8+packed==len(data):
      d=zlib.decompressobj(); out=d.decompress(data[at+8:])
      if d.eof and not d.unused_data and len(out)==size: return data[:at+4]+out
  raise ValueError(name+' has an unknown format')
def entries(path):
  with zipfile.ZipFile(path) as z:
    names=z.namelist()
    if len(names)!=len(set(names)): raise ValueError(path+' holds two files with the same name')
    return {n:hashlib.sha256(unpacked(n,z.read(n)) if n in HINTS else z.read(n)).hexdigest() for n in names if not n.startswith('META-INF/')}
a,b=entries(sys.argv[1]),entries(sys.argv[2])
bad=sorted(n for n in set(a)|set(b) if a.get(n)!=b.get(n))
for n in bad: print('DIFFERENT:',n)
print(f'{len(a)} files compared.')
if bad: print('RESULT: the release APK does NOT match this source.'); sys.exit(1)
print('RESULT: the release APK matches this source exactly (apart from its signature).')
