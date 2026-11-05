#!/bin/bash
# Runs a command with its long output in a log file, showing only the lines that match a pattern.
# Usage: quiet.sh LOG_FILE PATTERN COMMAND...
log=$1
pattern=$2
shift 2
"$@" > "$log" 2>&1
status=$?
grep -E "$pattern" "$log" | sort -u | head -200
[ "$status" -eq 0 ] || tail -30 "$log"
exit "$status"
