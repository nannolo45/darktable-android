#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Wait until the workflow token can make GitHub API calls again (21 Dec 2026).
# Every repository's GITHUB_TOKEN shares one hourly allowance of API calls; on a
# morning of many merges the builds used it up and the phone APK release was
# refused with HTTP 403. Call this before a retry: when fewer than MIN calls are
# left, it sleeps until GitHub's reset time (at most MAX_WAIT seconds).
# Asking for the rate limit does not count against it.
#
#   GH_TOKEN=... tools/ci/wait-api.sh [MIN] [MAX_WAIT]
set -uo pipefail
MIN="${1:-20}"; MAX_WAIT="${2:-3900}"
read -r remaining reset < <(gh api rate_limit --jq '.resources.core | "\(.remaining) \(.reset)"' 2>/dev/null || echo "? 0")
echo "API calls left: $remaining (resets at $(date -u -d "@$reset" +%H:%M:%SZ 2>/dev/null || echo '?'))"
[ "$remaining" = "?" ] && exit 0
if [ "$remaining" -lt "$MIN" ]; then
  wait=$(( reset - $(date +%s) + 15 ))
  [ "$wait" -gt "$MAX_WAIT" ] && wait="$MAX_WAIT"
  if [ "$wait" -gt 0 ]; then echo "waiting ${wait}s for the API allowance to reset"; sleep "$wait"; fi
fi
exit 0
