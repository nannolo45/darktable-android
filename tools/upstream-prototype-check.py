#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
# docs/UPDATE.md: list dt_* functions the bridge calls whose prototype changed or went between two darktable trees.
#   grep -rhoE "\bdt_[a-z0-9_]+\s*\(" engine/src/*.c | sed "s/\s*(//" | sort -u > used.txt
#   tools/upstream-prototype-check.py <old tree> <new tree> used.txt
import re,sys,os,glob
def protos(root):
    d={}
    for f in glob.glob(root+'/src/**/*.h',recursive=True):
        t=open(f,errors='replace').read()
        t=re.sub(r'/\*.*?\*/','',t,flags=re.S); t=re.sub(r'//[^\n]*','',t)
        for m in re.finditer(r'\b(dt_[a-z0-9_]+)\s*\(([^;{)]*(?:\([^)]*\)[^;{)]*)*)\)\s*[;{]',t):
            d.setdefault(m.group(1),set()).add(re.sub(r'\s+',' ',m.group(2)).strip())
    return d
a=protos(sys.argv[1]); b=protos(sys.argv[2])
used=set(open(sys.argv[3]).read().split())
for f in sorted(used):
    if f in a and f not in b: print("GONE",f)
    elif f in a and a[f]!=b.get(f): print("CHANGED",f,"\n  pin:",a[f],"\n  new:",b[f])
