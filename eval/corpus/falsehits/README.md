# Falsehits corpus

Regression corpus for the false hits of https://garrulus.app (`docs/false-hits.md`): works where a word was taken for a
name it is not (a database, a gene family, a product, a surname), and counter-examples where the same words are right.
It trains and tests the fixes of `docs/superpowers/specs/2026-12-15-false-hits-design.md`, and it is scored like the
curated set (corpus `curated`, authorships included). docId `garrulus:<work id>`.

## works.tsv

One row per work: `workId`, `word`, `role`, `split`, `note` (tab-separated, header row).

- **word** is the wrong name's first word as the index stores it ("Osca" for OSCA).
- **role** is `CASE` (production holds a wrong name for the word) or `COUNTER` (the word is a real taxon there, or a real
  genus stands before a method word, or the title is in capitals). The manifest strata are `FALSEHIT_CASE` and
  `FALSEHIT_COUNTER`.
- **split** is `dev` or `test`. All works of one word are in one split, and `FalseHitsSelector.read` refuses a file that
  breaks that. Counter-examples go with the word they are about (Scopus umbretta with Scopus, Sousa chinensis with Sousa).
- **note** says what the word is in that work. Look at the work before adding a row, and write it down.

The homonym census (`eval/scripts/homonym-census.sql`, read-only, run on production) lists the genus uninomials that
mostly stand without a species of their own genus and without italics. Its top rows are read on the site, and the
homonyms found get two works each in `works.tsv`.

## Documents

`eval falsehits-select` reads the works from the API (`eval/work/live-cache`) and builds an **excerpt** of each:

- a work whose licence is not CC-BY or CC0, or that the API serves without full text, is its title and abstract, rebuilt
  as the production finder reads them (`LiveDocuments`; the stored text is not kept for a closed licence and is rebuilt
  from the API, checked against `textSha256`);
- otherwise every TITLE and ABSTRACT block, every other block that holds the word as a whole word in any case, and up to
  30 REFERENCE blocks (those holding the word first, then the earliest), in the work's order with the API's block ids.
  The full-text blocks carry no italics or other styles (the API does not serve them).

Every block of a document is annotated and scored. Recall in reference lists is measured nowhere else: no other corpus
has gold for them. Names found only in reference blocks are never main subjects.

## Annotating

`eval/work/falsehits-tasks.json` (not committed) holds one Label Studio task per document with two predictions:

1. **draft** (first): the names the finder accepts (the defaults, `FINDER_CONFIG` merged in) **minus the wrong word**: for
   a CASE row every mention whose name starts with the word, ignoring case ("Osca" also removes "Osca gene" and the
   verbatim "OSCA"); for a COUNTER row nothing is removed. Production's main subjects are pre-filled, also minus the wrong
   word. A draft is never gold unchecked: where the word is a real genus in that work (Fraxinus in `garrulus:2221303`),
   put it back.
2. **pretag**: the raw union of italics, gnfinder and the finder, with authorships, contexts and production's main
   subjects. Use it to see what the draft dropped.

`data.reviewNotes` is shown as "Draft notes" and says "expected wrong: <word>" or "expected right: <word>".

Steps:

1. `eval falsehits-select` (needs `FINDER_DICTIONARY` or `--dictionary`, and gnfinder at `GNFINDER_URL`) writes
   `eval/corpus/falsehits/manifest.tsv`, `eval/work/falsehits-picks.jsonl.gz` and `eval/work/falsehits-tasks.json`.
2. Create a Label Studio project with `eval/labelstudio/config-live.xml` and import `eval/work/falsehits-tasks.json`.
3. In each task, start from the **draft** prediction ("Add as annotation"), check names and main subjects against the text
   and the note, fix, submit.
4. Export the project as JSON to `eval/work/ls-export-falsehits.json`, then
   `ls-import --export eval/work/ls-export-falsehits.json --manifest eval/corpus/falsehits/manifest.tsv --out eval/corpus/falsehits/gold.jsonl.gz`
   (with `FINDER_DICTIONARY` set for context ranks) and commit manifest and gold.

## Limits

The works were chosen for their false hits, so the corpus over-represents hard documents; do not quote it as an estimate
of production accuracy. The excerpts leave out the blocks that do not hold the word, so a name only found there is
unseen, in the gold and in the report.
