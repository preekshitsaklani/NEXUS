#!/usr/bin/env bash
# N-00: capture system-side measurements for the spike app into CSV rows.
#
# The app logs what it can see from the inside (tokens, speed, its own PSS) to runs.csv. This script adds
# what only adb can see from the outside: the OS's view of the app's memory, how much RAM the whole phone
# has available, battery and thermal state. Merge both with summarize.py.
#
#   ./capture_metrics.sh [-s SERIAL] [-p PACKAGE] [-o FILE] [-i SECONDS] [LABEL]
#
#   no -i      take ONE sample (and save the raw dumpsys text next to it, the protocol wants raw data)
#   -i 5       sample every 5 s until Ctrl-C (use during runs and the 15-minute sustained test)
#
# Parsing of dumpsys output depends on the Android build. If a field cannot be parsed it is written as NA
# and the raw dump is the source of truth; say so in SPIKE_REPORT.md rather than guessing.
set -u -o pipefail

PKG="dev.nexus.spike"
OUT="results/system_samples.csv"
INTERVAL=0
ADB=(adb)

while getopts "s:p:o:i:h" opt; do
  case "$opt" in
    s) ADB=(adb -s "$OPTARG") ;;
    p) PKG="$OPTARG" ;;
    o) OUT="$OPTARG" ;;
    i) INTERVAL="$OPTARG" ;;
    h|*) sed -n '2,15p' "$0"; exit 0 ;;
  esac
done
shift $((OPTIND - 1))
LABEL="${1:-sample}"

mkdir -p "$(dirname "$OUT")" "$(dirname "$OUT")/raw"
HEADER="utc_time,label,pss_total_kb,native_heap_pss_kb,mem_total_kb,mem_available_kb,battery_pct,battery_temp_c,charge_counter_uah,thermal_status"
[ -f "$OUT" ] || echo "$HEADER" > "$OUT"

# Run a command on the phone, strip Windows-style carriage returns.
sh_() { "${ADB[@]}" shell "$@" 2>/dev/null | tr -d '\r'; }

# First number on the first line matching a pattern (case-insensitive), or NA.
num() { local v; v=$(grep -m1 -iE "$1" | grep -oE "[0-9]+" | head -1); echo "${v:-NA}"; }

sample() {
  local ts meminfo battery thermal sysmem
  ts=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  meminfo=$(sh_ dumpsys meminfo "$PKG")
  battery=$(sh_ dumpsys battery)
  thermal=$(sh_ dumpsys thermalservice)
  sysmem=$(sh_ cat /proc/meminfo)

  # "TOTAL PSS:  123456  TOTAL RSS: ..." (newer builds) or "TOTAL   123456 ..." (older builds).
  local pss native memtotal memavail pct temp charge tstat
  pss=$(echo "$meminfo" | grep -m1 -E "TOTAL PSS:|^ *TOTAL +[0-9]" | sed -E 's/.*TOTAL PSS: *([0-9]+).*/\1/;t;s/^ *TOTAL +([0-9]+).*/\1/')
  case "$pss" in ''|*[!0-9]*) pss=NA ;; esac
  native=$(echo "$meminfo" | grep -m1 -E "^ *Native Heap" | awk '{print $3}')
  case "$native" in ''|*[!0-9]*) native=NA ;; esac
  memtotal=$(echo "$sysmem" | num '^MemTotal:')
  memavail=$(echo "$sysmem" | num '^MemAvailable:')
  pct=$(echo "$battery" | num '^ *level:')
  temp=$(echo "$battery" | grep -m1 -E '^ *temperature:' | grep -oE "[0-9]+" | head -1)
  [ -n "$temp" ] && temp=$(awk -v t="$temp" 'BEGIN{printf "%.1f", t/10}') || temp=NA
  charge=$(echo "$battery" | num 'charge counter:')
  tstat=$(echo "$thermal" | num 'thermal status:')

  echo "$ts,$LABEL,${pss:-NA},${native:-NA},$memtotal,$memavail,$pct,$temp,$charge,$tstat" | tee -a "$OUT"

  if [ "$1" = "raw" ]; then
    local stem="$(dirname "$OUT")/raw/${ts//[:]/}_${LABEL}"
    echo "$meminfo" > "${stem}_meminfo.txt"; echo "$battery" > "${stem}_battery.txt"
    echo "$thermal" > "${stem}_thermal.txt"; echo "$sysmem" > "${stem}_proc_meminfo.txt"
  fi
}

if ! "${ADB[@]}" get-state >/dev/null 2>&1; then
  echo "No device found. Check 'adb devices' (USB debugging on, authorization accepted)." >&2
  exit 1
fi

if [ "$INTERVAL" -eq 0 ]; then
  sample raw
else
  trap 'echo; echo "Stopped. Rows are in $OUT"; exit 0' INT TERM
  echo "Sampling every ${INTERVAL}s into $OUT (Ctrl-C to stop). Columns: $HEADER" >&2
  sample raw
  while true; do sleep "$INTERVAL"; sample no; done
fi
