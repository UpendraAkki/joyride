#!/usr/bin/env bash
# The owner's limit for what people download: the shrunk app is never bigger than 22 MB.
set -euo pipefail
size="$(stat -c %s "$1")"
echo "$(basename "$1"): $size bytes, limit 22000000" | tee -a "${GITHUB_STEP_SUMMARY:-/dev/null}"
test "$size" -le 22000000
