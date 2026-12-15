# Evaluation (`eval`)


Run the CLI after `mvn -B -DskipTests install` with `mvn -q -pl eval exec:java -Dexec.args="<command> ..."`; `--help`
on any command lists its options.
Without a writable `~/.m2` (a sandbox), build with `mvn -o -B -DskipTests -pl eval -am package` and run
`java --enable-native-access=ALL-UNNAMED -cp <the jars of eval, finder-core and finder-api plus their dependencies>
org.catalogueoflife.garrulus.eval.EvalCli <command> ...` from the repository root.

- **Prerequisites:**
  - A running native gnfinder for the gnfinder and pipeline finders (`GNFINDER_URL`, default
    `http://localhost:8778`; see CLAUDE.md "gnfinder").
  - The COL dictionary for pipeline, mode B and tune: `--dictionary <file>` or `FINDER_DICTIONARY`.
- **Dictionary** (not committed): `build-dictionary --xr https://download.checklistbank.org/col/xr_latest_coldp.zip
  --out eval/work` writes `eval/work/dictionary-<releaseKey>.bin` (format v2, about 46 MB).
  Rebuild it for a new XR and after a format change; an old format fails with a message saying so.
- **Corpora** (committed): `eval/corpus/pensoft` is the silver set (300 CC-BY articles, 100 dev / 200 test, rebuilt by
  `rebuild-pensoft`). `eval/corpus/curated` holds the manifest and the hand-fixed gold `gold.jsonl.gz` (imported
  2026-11-18 by `ls-import --out eval/corpus/curated/gold.jsonl.gz` from the Label Studio project "Garrulus curated": 111
  documents, 860 names, 109 acts, 21 main-subject names).
  - Curated abstracts whose licence does not allow storing the text are stored without it and re-fetched from OpenAlex
    on every read (the SHA-256 checks the text). The answers are kept in `eval/work/openalex-cache/works/<OpenAlex id>.json`
    and read from there when present, so a run needs no network once they exist (the files can also be written with curl).
  - `ls-export` writes the Label Studio tasks (`eval/work/curated-tasks.json`, not committed). Its pre-tags are the union
    of italics, gnfinder and pipeline, rejected pipeline candidates included, each region scored (judge score, else
    1.0). It needs gnfinder and the dictionary.
  - `ls-export --min-score 0.1` (default) leaves out name pre-tags scoring below 0.1 (rejected common words such as
    "The"). Pipeline acts are pre-tagged too: an `Act` region with its `act_type` and an `act_of` link.
  - `curated-add-acts` added the ACTS stratum on 2026-11-15 (12 documents, 2 dev): act-rich excerpts of three CC-BY PDFs
    (GROBID, `--pdf path|docId|doi|licence|language|source`) and one abstract with act markers per journal (`--journal
    S…[:lang]`). It appends to `manifest.tsv` and `eval/work/curated-picks.jsonl.gz` and writes the new picks alone to
    `eval/work/curated-picks-acts.jsonl.gz`, for `ls-export --picks … --out eval/work/curated-tasks-acts.json`.
  - `eval/corpus/live` (2026-12-02, `live-select`, see its `README.md`): 196 title-and-abstract documents drawn from what
    https://garrulus.app indexes (`--api`), one per journal, English and zh/es/fr/de/pt/ru, rebuilt as production reads
    them (Crossref JATS italics kept). Test is random and kept untouched; dev is the most uncertain third of a random pool.
    It writes the manifest, `eval/work/live-picks.jsonl.gz` and the Label Studio tasks `eval/work/live-tasks.json`, which
    also pre-fill Authorship and Context regions and production's main subjects. Texts that may not be stored come back
    from `eval/work/live-cache`, else from the API and Crossref (docId `garrulus:<work id>`).
  - `ls-import` infers what the annotation leaves out, unless `--strict` is given (explicit values always win):
    an Act without act_type gets its type from `ActPatterns` (plus "nom. rest." as STAT_REV, "<higher rank abbrev> n." as
    HIGHER_NOV); an Act without an `act_of` relation links to the nearest Name ending before it in the same block, with no
    other Name or Act in between and at most 80 code points of gap; a Context without ranks text and rank word gets
    "rank: Name" pairs, else names split on ":" or "," ranked by the COL dictionary (`--dictionary` or `FINDER_DICTIONARY`),
    then suffix rules, else UNRANKED. Every inferred value is listed in `eval/work/ls-import-inferred.tsv` (docId, region id,
    kind, region text, value, gap); check it after each import. Failures of all tasks are reported together.
  - The curated gold also has authorships: an `Authorship` region belongs to the `Name` right before it (spaces,
    commas, `*`, `+`, `\` and linked `Act` regions may lie between, "Bacillidae* subcl. n. Cavalier-Smith"). Reports on the
    curated corpus add an `authorship` row (matched spans only, whitespace ignored); other corpora have none.
- **Runs:** `run --finder italics|gnfinder|pipeline|remote:<url> --corpus eval/corpus/pensoft --split dev|test --mode A|B`
  (`--match STRICT|OVERLAP`, `--doc-level`, `--label <variant>`).
  - Reports land in `eval/reports/{date}-{finder}[-{label}]-{corpus}-{split}-{mode}-{match}[-doc].md` plus `.json`, and
    are committed. The JSON holds the names counts per document (`namesByDocument`); span reports also count `absorbed`,
    the missed gold names lying inside a longer candidate (accepted or rejected).
  - `compare --base <report.json> --new <report.json>` gives the names F1 difference of two runs on the same documents
    with a 95% interval (paired bootstrap over documents, `--iterations 10000`, `--seed 42`) and a verdict (better, worse,
    no significant difference).
  - `tune`, `train-judge` and `llm-judge` start from the defaults with `FINDER_CONFIG` merged in, like `run`.
  - `build-lexicon --xr <XR zip> --geonames <dir> --out <file>` builds the finder's lexicon resource of author surnames
    (authorship columns of the XR, seen twice) and one-word places (GeoNames cities1000, admin1/admin2 codes,
    countryInfo; download them from https://download.geonames.org/export/dump/). The config key `lexicon` names the
    resource (`lexicon-v2`); a rebuilt resource gets a new name, which changes the configHash. A word that is the uninomial
    of an accepted COL usage (genus or higher) is in neither list (else a genus such as Rana or Rosa would be blocked).
  - `gap --corpus <dir> --split dev|test [--finder <name>]` counts the gold names whose first word (all caps read as
    "Carabidae") the COL dictionary knows as neither genus nor uninomial, abbreviations apart, and with `--finder` how
    many of those that finder finds with the exact span (mode A).
  - `gold-suspects --corpus <dir> --split dev,test [--high 0.8 --low 0.2]` lists where the judge (defaults plus
    `FINDER_CONFIG`) and the gold disagree strongly: confident candidates no gold name touches (UNTAGGED), confident
    candidates overlapping a gold name with another span (BOUNDARY), gold names the judge firmly rejects (DOUBTFUL), into
    `eval/work/gold-suspects.tsv` (`--out`), and which features mark the untagged ones (a silver corpus's conventions).
  - `explain (--work <id>... [--api <base>] | --corpus <dir> --doc <docId>) [--match <regex>]` prints every name
    candidate of one document, one block each: block type, verbatim, name, kind, `CERTAIN` / `judged:ACCEPT` /
    `judged:reject`, the judge's score, gnfinder's odds, 45 code points of context either side, and the features that
    contributed (value times weight, largest first). The finder is the defaults plus `FINDER_CONFIG`, so the score is
    the production one; `--match` keeps the candidates whose verbatim or name contains a match. A work is read from the
    API (its full text when served, else title and abstract with Crossref's JATS if reachable; nothing is cached) and
    needs gnfinder like `run`. A `--corpus` document is read from the stored gold, and one of the test split is refused
    (explain shows dev and train documents only). Use it to see why a false hit is accepted and to check a fix.
  - `gold-fix --corpus eval/corpus/curated [--annotated <LS export>] [--dry-run]` applies the hand fixes listed in
    `<corpus>/gold-fixes.tsv` (add, remove, respan, authorship; spans named by text and occurrence, never offsets) and
    writes the gold back; run it after every `ls-import` of that corpus. With `--annotated` (the Label Studio export the
    gold came from, e.g. `eval/work/ls-export-curated.json`) a document whose OpenAlex text changed since the annotation
    is rebased onto the new text (`GoldRebase`; lost spans and new text are printed) instead of being left out of every
    run. Applied 2026-12-02: 67 fixes (names inside classifications, Darwin Core fields, spans) and 11 rebased documents,
    860 to 912 names; the curated test is 80 documents again (71 since OpenAlex changed 9 of its abstracts).
- **Mode B** (PDF path):
  - Start GROBID with `docker compose --profile grobid up -d grobid` (`GROBID_URL`, default `http://localhost:8070`).
  - `fetch-pdf --corpus eval/corpus/pensoft` fills `eval/work/pdf/`: per document the PDF, GROBID's TEI and the source
    URL. PDFs come from the PMC open data copy on AWS when there is one (identical in spot checks (MD5)); pensoft.net is the fallback
    and is throttled to a few KB/s.
  - `run --mode B` reads that cache, fetches what is missing, and always scores names per document. With
    `--cache-only` it skips uncached documents instead, so all finders score the same set. Skipped documents are listed
    in the report.
- **Salience tuning:** `tune-salience --corpus eval/corpus/curated --split dev [--report eval/work/salience-tuning.md]`
  runs the pipeline finder (needs gnfinder and the dictionary), builds the salience inputs per document with the
  indexer's code (ubiquity 0) and searches title, abstract, act, heading, share, repeat and threshold by coordinate
  descent (two starts: the defaults and flat 0.2 weights; grids 0 to 0.5 and 0.20 to 0.60) for the best micro F1 of main-subject
  names against the curated labels (documents with at least one label only). It prints `garrulus.salience.*`
  overrides; copy them into `indexer/src/main/resources/application.yml` by hand. A document with only TITLE/ABSTRACT blocks counts as abstract-only.
- **Tuning stage hand-over** (fixing the gold, import, baselines, tune, tune-salience, rescore): `docs/tuning.md`.
- **Trained judge (M7, `docs/judging.md`):** `train-judge --corpus eval/corpus/curated --corpus eval/corpus/pensoft
  --mode-b --test` fits every judge weight and the bias by logistic regression on the dev candidates (mode B from the PDF
  cache, GROBID running) and prints the overrides for `pipeline-defaults.json`; a feature no training candidate has
  keeps its weight. The threshold comes from held-out predictions (5 folds by article, so mode A, mode B and the `#abs`
  variant of one article share a fold): of the thresholds within one bootstrap standard error of the best held-out F1,
  the one nearest 0.5 (the curve is flat around its top). Also `--split dev,train` (with `eval/work/pensoft-train`, see
  `eval/corpus/pensoft-train-manifest.tsv`), `--abstracts` (abstract-only targets), `--balance` (every target weighs
  the same) and `--by-corpus` (every weight gets a shared copy and one per corpus, curated or Pensoft, so Pensoft's
  tagging conventions stay in its copy; the curated judge is printed). `--weight <corpus directory name>=<factor>`
  (repeatable, a positive number, the name as in `--corpus`: `falsehits` for `eval/corpus/falsehits`) lets the examples of
  every target of that corpus (mode A, mode B, abstracts) weigh `<factor>` times as much, in the fit and in every
  cross-validation fold, so that a small corpus is not drowned by thousands of documents; the printed log loss is then a
  weighted mean, while the held-out F1 and the counts of documents stay unweighted. A name that matches no `--corpus`, a
  factor that is not positive and finite, a value without `=` and a repeated name are usage errors. Without it nothing
  changes; with it, one line names the weights applied. `llm-judge ... --overrides-file <file> --model <ollama model>` measures a local Ollama model
  (`--ollama`, default `http://localhost:11434`) deciding the trained judge's gray zone (`--low 0.2 --high 0.8`);
  answers are cached in `eval/work/llm/`. `run --finder pipeline` merges the JSON file `FINDER_CONFIG` into the defaults,
  to compare judges on the same documents. A curated abstract whose OpenAlex text changed since its annotation is left
  out with a warning.
- **Tuning:** `tune --corpus eval/corpus/pensoft --split dev --modes A,B` is a grid search over the judge threshold and
  weights.
  - It prints the best overrides; copy them into
    `finder-core/src/main/resources/org/catalogueoflife/garrulus/finder/pipeline/pipeline-defaults.json`. That changes
    the finder's `configHash`.
  - Tune on dev only; reports quote test. Mode B is in the objective because GROBID TEI has no italics (ADR-0002).
- **ITs:**
  - `GnfinderClientIT` runs in every `verify`.
  - `GrobidIT` is excluded unless `-Pgrobid` is given, because the GROBID image is 1.2 GB.
- **Never commit** `eval/work/` or `eval/reports/OVERLAP/`.
