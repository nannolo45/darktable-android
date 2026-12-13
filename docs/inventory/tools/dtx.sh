#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Helpers to drive desktop darktable under Xvfb. Source this file.
#   dtx_start            start Xvfb :99 (1920x1080), openbox, darktable
#   k <keys...>          send key(s) to the focused window (xdotool syntax)
#   c X Y [button]       click at absolute screen coordinates
#   shot NAME [WxH+X+Y]  screenshot (optionally cropped) -> $SHOTS/NAME.png (pngquant)
export DISPLAY=${DISPLAY:-:99}
export DT=${DT:-/opt/darktable/bin/darktable}
export CONF=${CONF:-/home/claude/dt-config}
export PHOTOS=${PHOTOS:-/home/claude/dt-test-photos}
export SHOTS=${SHOTS:-/home/claude/darktable-android/docs/inventory/screenshots}
export LANG=C.UTF-8 LC_ALL=C.UTF-8
dtx_start() {
  pgrep -f "Xvfb :99" >/dev/null || { Xvfb :99 -screen 0 1920x1080x24 -nolisten tcp & sleep 2; }
  pgrep -x openbox >/dev/null || { openbox & sleep 1; }
  mkdir -p "$CONF"
  "$DT" --configdir "$CONF" --cachedir "$CONF/cache" "$@" > /tmp/dt.log 2>&1 &
  for i in $(seq 60); do xdotool search --name "darktable" >/dev/null 2>&1 && break; sleep 1; done
  sleep 4
  wid=$(xdotool search --name "darktable" | head -1)
  xdotool windowmove "$wid" 0 0 windowsize "$wid" 1920 1080 windowactivate "$wid" 2>/dev/null
  sleep 1
}
dtx_stop() { pkill -f /opt/darktable/bin/darktable; sleep 5; pkill -9 -f /opt/darktable/bin/darktable; rm -f /home/claude/dt-config/*.lock; sleep 1; }
k() { for x in "$@"; do xdotool key --clearmodifiers "$x"; sleep 0.4; done; }
typ() { xdotool type --delay 40 "$1"; }
c() { xdotool mousemove "$1" "$2"; sleep 0.2; xdotool click "${3:-1}"; sleep 0.6; }
mv() { xdotool mousemove "$1" "$2"; sleep 0.3; }
shot() {
  local n=$1 g=$2 f="$SHOTS/$1.png"
  import -silent -window root /tmp/_full.png
  if [ -n "$g" ]; then convert /tmp/_full.png -crop "$g" +repage "$f"; else cp /tmp/_full.png "$f"; fi
  pngquant --force --quality 50-80 --speed 3 --output "$f" "$f" 2>/dev/null
  # keep under ~200 KB: downscale if needed
  while [ "$(stat -c %s "$f")" -gt 210000 ]; do convert "$f" -resize 85% "$f"; pngquant --force --quality 40-70 --output "$f" "$f" 2>/dev/null; done
  echo "$f $(stat -c %s "$f")"
}
full() { import -silent -window root /tmp/full.png; convert /tmp/full.png -resize 50% /tmp/half.png; }
# run Lua inside darktable (needs tools/luarc copied to $CONF/luarc)
lua() { rm -f /tmp/dtcmd.out; echo "$1" > /tmp/dtcmd; for i in $(seq 50); do [ -f /tmp/dtcmd.out ] && break; sleep 0.1; done; cat /tmp/dtcmd.out 2>/dev/null; echo; }
# expand only one utility module (Lua id) and screenshot a panel region
libshot() { # libshot <lua-lib-id> <shot-name> <geometry>
  lua "local dt=require 'darktable'; for k,v in pairs(dt.gui.libs) do pcall(function() if v.visible and v.expandable and k~='$1' then v.expanded=false end end) end; dt.gui.libs['$1'].expanded=true; return 'ok'" >/dev/null
  mv 960 1075; sleep 1.5; shot "$2" "$3"
}
# screenshot the active (dialog) window
winshot() {
  eval "$(xdotool getactivewindow getwindowgeometry --shell)"
  shot "$1" "$((WIDTH+4))x$((HEIGHT+28))+$((X-2))+$((Y-52))"
}
