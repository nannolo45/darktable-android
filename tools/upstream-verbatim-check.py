#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
# docs/UPDATE.md: compare every block marked "copied verbatim" in engine/src with two darktable source trees.
#   tools/upstream-verbatim-check.py engine/src <old darktable tree> <new darktable tree>
import re,sys,os
eng, old, new = sys.argv[1:4]
def norm(s): return re.sub(r'\s+',' ',s).strip()
for fn in sorted(os.listdir(eng)):
    if not fn.endswith('.c'): continue
    lines=open(os.path.join(eng,fn)).read().split('\n')
    i=0
    while i<len(lines):
        m=re.search(r'---- copied verbatim from (src/\S+?\.(?:c|cc|h))',lines[i])
        if m:
            src=m.group(1); j=i+1
            while j<len(lines) and 'end of copy' not in lines[j] and 'copied verbatim' not in lines[j]: j+=1
            body=lines[i+1:j]
            # split into chunks of contiguous non-comment-only lines; check each function-sized chunk
            txt=norm('\n'.join(body))
            def has(root):
                p=os.path.join(root,src)
                return os.path.exists(p) and txt in norm(open(p,errors='replace').read())
            # line-level check: count body lines missing from source
            def miss(root):
                p=os.path.join(root,src)
                if not os.path.exists(p): return -1
                s=open(p,errors='replace').read()
                return sum(1 for l in body if l.strip() and l.strip() not in s)
            print(f"{fn}:{i+1} {src} lines={len(body)} missing_in_pin={miss(old)} missing_in_master={miss(new)}")
            i=j if j<len(lines) and 'copied verbatim' in lines[j] else j+1
            continue
        i+=1
