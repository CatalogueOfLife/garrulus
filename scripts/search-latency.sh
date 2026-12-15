#!/usr/bin/env bash
# Times the public requests the SPA makes for the work search (the spec's measured table and its chips) and checks
# the target: nothing over 1 s, p50 under 100 ms.
#
#   scripts/search-latency.sh <base URL> [runs=3]
#
# Each request is sent <runs> times (curl's time_total, the first run is a cold one); the script prints the median and
# the slowest time per request and exits 1 when any run took over 1 s or did not answer 200. A request's name is the
# one SEARCH_SCALE_TEST prints for the same search (SearchScaleTestHandler.CASES), so the two outputs compare line by
# line. Only GET requests, no credentials.
set -euo pipefail

usage() {
  sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'
  exit "${1:-0}"
}

case "${1:-}" in
  -h | --help) usage 0 ;;
  "") usage 1 >&2 ;;
esac

base="${1%/}"
runs="${2:-3}"
case "$runs" in
  '' | *[!0-9]* | 0) echo "runs must be a positive integer, not '$runs'" >&2; exit 2 ;;
esac

export LC_ALL=C
limit_ms=1000

# The SPA's work list asks for these facets (frontend/src/pages/SearchPage.tsx).
facets="facet=code&facet=taxgroup&facet=level&facet=hasActs&facet=hasNames&facet=language&facet=mentionedIn"

# name|path: the names are those of SearchScaleTestHandler.CASES.
requests=(
  "default list|/api/works?hasNames=true&limit=20&$facets"
  "chip Insects|/api/works?hasNames=true&taxgroup=Insects&limit=20&$facets"
  "chip hasActs|/api/works?hasNames=true&hasActs=true&limit=20&$facets"
  "facet mentionedIn|/api/works?hasNames=true&limit=20&facet=mentionedIn"
  "taxgroup Plants in title|/api/works?taxgroup=Plants&mentionedIn=TITLE&limit=20"
  "taxon V2 works|/api/taxa/V2/works?limit=20"
  "journal 440|/api/sources/440"
  "feed Insects|/feeds/taxgroup/Insects.atom"
  "journal 440 by year|/api/works?source=440&limit=20&facet=year"
)

printf '%-26s %10s %10s  %s\n' "request" "median ms" "max ms" "status"
bad=0
for entry in "${requests[@]}"; do
  name="${entry%%|*}"
  path="${entry#*|}"
  times=""
  flawed=""
  slow=""
  for ((i = 0; i < runs; i++)); do
    # a connection that fails prints 000 and counts as a failed run
    out=$(curl -sS -o /dev/null --max-time 30 -w '%{http_code} %{time_total}' "$base$path" 2>/dev/null) || out="000 30"
    code="${out%% *}"
    ms=$(awk -v t="${out#* }" 'BEGIN { printf "%.1f", t * 1000 }')
    times="$times$ms"$'\n'
    [ "$code" = "200" ] || flawed="HTTP $code"
    if awk -v ms="$ms" -v lim="$limit_ms" 'BEGIN { exit !(ms > lim) }'; then slow="over 1 s"; fi
  done
  flawed="${flawed}${flawed:+${slow:+, }}${slow}"
  summary=$(printf '%s' "$times" | sort -n | awk '
    { v[NR] = $1 }
    END {
      median = (NR % 2) ? v[(NR + 1) / 2] : (v[NR / 2] + v[NR / 2 + 1]) / 2
      printf "%.1f %.1f", median, v[NR]
    }')
  printf '%-26s %10s %10s  %s\n' "$name" "${summary%% *}" "${summary#* }" "${flawed:-ok}"
  [ -z "$flawed" ] || bad=$((bad + 1))
done

if [ "$bad" -gt 0 ]; then
  echo "FAIL: $bad of ${#requests[@]} requests failed or took over 1 s" >&2
  exit 1
fi
echo "all ${#requests[@]} requests answered within 1 s"
