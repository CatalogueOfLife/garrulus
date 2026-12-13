#!/usr/bin/env bash
# One-off (M6d phase 5): adds the journals of the 2026-12-09 research that Garrulus lacks, then seeds their routes.
# Run it once after the deploy, with Markus's go-ahead, first with --dry-run.
#
#   GARRULUS_URL=https://garrulus.app ADMIN_TOKEN=... scripts/m6d-research-journals.sh [--dry-run]
#
# GARRULUS_URL (the web app, no trailing slash) and ADMIN_TOKEN come from the environment only; nothing is stored here.
#   (1) journals with an ISSN: skipped when Garrulus already holds one of their ISSNs (a search, and a 409 on the
#       POST), else POST /api/admin/sources {"issn","title","tier":"FOLLOWED"}; the journal is added by the indexer
#       (ADD_SOURCE) and identified, which takes a moment.
#   (2) journals without an ISSN, each with its route: POST /api/admin/sources {"title","homepage","tier":"FOLLOWED",
#       "route":{"layer","config"}}; a 409 means it is known.
#   (3) SEED_ROUTES: adds the routes of routes-seed.tsv to the journals it finds by ISSN (idempotent). Journals added
#       in (1) exist only once the indexer has run their ADD_SOURCE tasks: when SEED_ROUTES ran before that, run it
#       again later (the admin Tasks page shows the ADD_SOURCE tasks; or POST the task by hand as printed at the end).
# --dry-run prints every call and sends nothing; it needs no URL and no token.
set -euo pipefail

usage() {
  sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'
  exit "${1:-0}"
}

dry=false
for arg in "$@"; do
  case "$arg" in
    --dry-run) dry=true ;;
    -h | --help) usage 0 ;;
    *) echo "unknown argument: $arg" >&2; usage 1 >&2 ;;
  esac
done

if $dry; then
  base="${GARRULUS_URL:-<GARRULUS_URL>}"
else
  : "${GARRULUS_URL:?set GARRULUS_URL, e.g. https://garrulus.app}"
  : "${ADMIN_TOKEN:?set ADMIN_TOKEN}"
  base="${GARRULUS_URL%/}"
fi

# JSON string content of $1: backslashes and double quotes escaped.
js() { printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g'; }

# The reverse for lines read from the JSON answer: \" and \\ back to " and \ (a backslash pair is taken first, so a
# title ending in a backslash stays right).
json_unescape() {
  local mark
  mark="$(printf '\001')"
  sed -e "s/\\\\\\\\/$mark/g" -e 's/\\"/"/g' -e "s/$mark/\\\\/g"
}

# call METHOD PATH [BODY]: prints the call (--dry-run) or sends it and prints the answer. A 409 is no failure (the
# journal is known); any other error status stops the script after printing the body. Sets $status to the HTTP status
# (200 in a dry run).
status=200
call() {
  local method="$1" path="$2" body="${3:-}"
  if $dry; then
    local q="'" shown
    if [ -n "$body" ]; then
      shown="${body//$q/$q\\$q$q}"
      printf 'curl -X %s "%s/%s" -H "X-Admin-Token: <ADMIN_TOKEN>" -H "Content-Type: application/json" -d '"'"'%s'"'"'\n' \
        "$method" "$base" "$path" "$shown"
    else
      printf 'curl -X %s "%s/%s" -H "X-Admin-Token: <ADMIN_TOKEN>"\n' "$method" "$base" "$path"
    fi
    status=200
    answer=""
    return 0
  fi
  local out rc=0
  out="$(mktemp)"
  local args=(--silent --show-error --fail-with-body --output "$out" --write-out '%{http_code}' -X "$method"
    -H "Content-Type: application/json")
  [ -n "$body" ] && args+=(--data "$body")
  # the token goes in through a header file read from a pipe, never on the command line
  status="$(curl "${args[@]}" -H @<(printf 'X-Admin-Token: %s\n' "$ADMIN_TOKEN") "$base/$path")" || rc=$?
  answer="$(cat "$out")"
  rm -f "$out"
  printf '%s %s -> %s %s\n' "$method" "$path" "$status" "$answer"
  if [ "$rc" -ne 0 ] && [ "$status" != 409 ]; then
    echo "stopped: $method $path failed (curl exit $rc, HTTP $status)" >&2
    exit 1
  fi
}

# ---------------------------------------------------------------------------------------------------------------
# (1) Journals with an ISSN: "ISSN[,ISSN...]|title" (the first ISSN is the one added, titles as in the research table)
issn_journals=(
  "2643-4806,2643-4776|The Taxonomic Report of the International Lepidoptera Survey"
  "1407-8619|Baltic Journal of Coleopterology"
  "0440-1298|Erforschung biologischer Ressourcen der Mongolei"
  "1697-2694,2386-3803|Nemus. Revista de l'Ateneu de Natura"
  "2334-6590,2334-766X|Biologia Serbica"
  "1525-9153|Amphibian & Reptile Conservation"
  "1570-0399|Cainozoic Research"
  "2542-8578,0017-2294|Gorteria"
  "1759-0116,2517-2751|ZooNova"
  "2269-6016,2970-4960|Faunitaxys"
  "2590-3403|Cactologia Phantastica"
  "0212-3010|Iberus"
  "2755-9653,2755-9661|Cathaica: Chinese Journal of Malacodiversity"
  "0005-6219|Basteria"
  "2457-0761|Journal of Biodiversity and Conservation"
  "1267-2157|Besoiro"
  "0973-1555,2348-7372|Halteres"
  "1937-7835|Journal of the Ocean Science Foundation"
  "2544-039X,0867-1966|Annals of the Upper Silesian Museum in Bytom, Entomology"
  "0754-9962|Bulletin de la Société Herpétologique de France"
  "1210-6100|Klapalekiana"
  "2690-3245|PalmArbor"
  "1341-1160,2759-9884|Japanese Journal of Systematic Entomology"
  "1348-2955,2189-7697|Venus"
  "1346-7565,2189-7042|Acta Phytotaxonomica et Geobotanica"
  "0389-1445,2189-8499|Edaphologia"
  "1881-9052,2434-091X|Bulletin of the National Museum of Nature and Science, Series A (Zoology)"
  "2433-412X|Journal of Protistology"
  "0392-7296|Giornale Italiano di Entomologia"
  "3077-8549|Ephemera"
  "1626-3596|Richardiana"
  "1978-9807|Suara Serangga Papua"
  "0006-8136,2658-6339|Botanicheskii Zhurnal"
  "3115-9001|Taxonomy and Biosystematics"
)

echo "== (1) journals with an ISSN"
for entry in "${issn_journals[@]}"; do
  issns="${entry%%|*}"
  title="${entry#*|}"
  known=false
  IFS=',' read -r -a list <<<"$issns"
  for issn in "${list[@]}"; do
    call GET "api/admin/sources?q=$issn&limit=1"
    if ! $dry && [[ "$answer" != *'"total":0'* ]]; then known=true; fi
  done
  if $known; then
    echo "known: $title ($issns)"
    continue
  fi
  call POST "api/admin/sources" "{\"issn\":\"${list[0]}\",\"title\":\"$(js "$title")\",\"tier\":\"FOLLOWED\"}"
  if [ "$status" = 409 ]; then
    echo "known: $title ($issns)"
  elif ! $dry; then
    # the 202 lists the journals with the same title (any tier or status); nothing is refused, but an admin should look
    similar="$(printf '%s' "$answer" | grep -o '"similar":\[.*\]' | grep -Eo '"title":"([^"\\]|\\.)*"' | sed -e 's/^"title":"//' -e 's/"$//' | json_unescape || true)"
    if [ -n "$similar" ]; then
      echo "similar titles already held (check for a duplicate): $(printf '%s' "$similar" | paste -sd ';' - | sed 's/;/; /g')"
    fi
  fi
done

# ---------------------------------------------------------------------------------------------------------------
# (2) Journals without an ISSN, with their route: "title|homepage|layer|config"
# (Geomare Zoologica and Zoolentia have no site of their own: their homepage is their Zenodo search)
echo "== (2) journals without an ISSN"
no_issn_journals=(
  'Catharsius La Revue|https://www.catharsius.org/|ZENODO|{"journalTitle":"Catharsius La Revue"}'
  'Geomare Zoologica|https://zenodo.org/search?q=%22Geomare%20Zoologica%22|ZENODO|{"journalTitle":"Geomare Zoologica"}'
  'Zoolentia|https://zenodo.org/search?q=%22Zoolentia%22|ZENODO|{"journalTitle":"Zoolentia"}'
  'Bulletin of the National Museum of Natural History, Malta|https://www.um.edu.mt/library/oar/handle/123456789/125980|OAI|{"base":"https://www.um.edu.mt/library/oar/oai/request","set":"com_123456789_125980","prefix":"oai_dc"}'
  "Monografies de la Societat d'Història Natural de les Balears|https://ibdigital.uib.es/greenstone/library/collection/monografiesHistoriaNatural|OAI|{\"base\":\"https://ibdigital.uib.es/greenstone/oaiserver\",\"set\":\"monografiesHistoriaNatural\",\"prefix\":\"oai_dc\"}"
)
for entry in "${no_issn_journals[@]}"; do
  IFS='|' read -r title homepage layer config <<<"$entry"
  call POST "api/admin/sources" \
    "{\"title\":\"$(js "$title")\",\"homepage\":\"$(js "$homepage")\",\"tier\":\"FOLLOWED\",\"route\":{\"layer\":\"$layer\",\"config\":$config}}"
  if [ "$status" = 409 ]; then echo "known: $title"; fi
done

# ---------------------------------------------------------------------------------------------------------------
# (3) SEED_ROUTES (idempotent; a key of its own so that it can be queued again later)
echo "== (3) SEED_ROUTES"
stamp="$(date -u +%Y%m%dT%H%M%SZ)"
call POST "api/admin/tasks" "{\"type\":\"SEED_ROUTES\",\"payload\":{},\"priority\":\"LIVE\",\"dedupKey\":\"seed-routes:m6d-research:$stamp\"}"
echo "Done. Once the indexer has run the ADD_SOURCE tasks above, queue SEED_ROUTES once more (the same call, a new dedupKey)."
