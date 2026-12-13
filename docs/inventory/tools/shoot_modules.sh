#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Expand each processing module in darkroom and screenshot the right panel.
# Usage: shoot_modules.sh <iops.json> [op ...]   (darktable must be in darkroom)
source "$(dirname "$0")/dtx.sh"
J=$1; shift
ops="$*"
[ -z "$ops" ] && ops=$(python3 -I -c "import json,sys;print(' '.join(m['op'] for m in json.load(open(sys.argv[1])) if not m['hidden'] and m['op']!='useless'))" "$J")
depr=$(python3 -I -c "import json,sys;print(' '.join(m['op'] for m in json.load(open(sys.argv[1])) if m['deprecated']))" "$J")
G=368x905+1538+138
for op in $ops; do
  if [[ " $depr " == *" $op "* ]]; then pre="modules: deprecated"; else pre="modules: all"; fi
  lua "local dt=require 'darktable'; dt.gui.action('lib/modulegroups/preset/$pre','','activate',1.0)" >/dev/null
  sleep 0.8
  name=$(python3 -I -c "import json,sys;print([m['name'] for m in json.load(open(sys.argv[1])) if m['op']==sys.argv[2]][0])" "$J" "$op")
  c 1893 131; c 1700 128; xdotool type --delay 50 "$name"; sleep 0.8
  r=$(lua "local dt=require 'darktable'; return dt.gui.action('iop/$op','show','on',1.0)")
  mv 1200 1075; sleep 2
  # wait until the panel stops changing
  prev=""; for i in 1 2 3 4 5 6 7 8; do
    import -silent -window root -crop $G /tmp/_s.png; h=$(md5sum < /tmp/_s.png)
    [ "$h" = "$prev" ] && break; prev=$h; sleep 1; done
  shot "iop_$op" $G >/dev/null
  echo "$op $r"
done
