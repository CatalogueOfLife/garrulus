# Live curated set

Hand-checked gold of 196 title-and-abstract documents drawn on 2026-12-02 from what https://garrulus.app indexes
(`eval live-select`, seed 42). Annotated with the curated guidelines (`eval/GUIDELINES.md`); the gold is scored like the
curated set (corpus `curated`, authorships included).

- **Documents** are rebuilt as the production finder reads an abstract-level work: the title and Crossref's JATS abstract
  when there is one (italics kept; 23 documents), else the API's plain abstract. docId `garrulus:<work id>`. Texts whose
  licence is not CC-BY or CC0 are not stored; they are rebuilt from `eval/work/live-cache` (the answers of the selection),
  else from the API and Crossref, and checked against `textSha256`.
- **Languages:** 50 + 50 English, 8 + 8 each of zh, es, fr, de, pt, ru (test + dev). Many zh works have a Chinese title and
  an English abstract.
- **Journals:** one work per journal over the whole set; only a language that runs out takes a second (zh: 15 journals).
  No DOI of the curated or Pensoft corpora.
- **test** is a plain random sample. Keep it untouched until a decision needs it.
- **dev** holds the most uncertain documents of a random pool three times its size: the spans the judges of
  `eval/configs/base-final2.json` and `evidence-p12.json` score between 0.15 and 0.85, plus those they disagree on (mean
  2.7 per document, against 1.1 on test). Dev therefore over-represents hard documents; do not quote it as an estimate of
  production accuracy.

## Annotating

`eval/work/live-tasks.json` (not committed) holds one Label Studio task per document with two predictions:

1. **draft** (first): a review of every document against the guidelines. Machine pre-tags were kept, dropped or
   re-spanned, missed names, authorships, acts and contexts were added, and main subjects were decided by §6 (not
   production's salience). Names the machine never proposed carry score 0.5, so they sort among the doubtful ones. The
   reviewer's doubtful decisions are in `data.reviewNotes`, shown as "Draft notes" above the text.
2. **pretag**: the raw union of italics, gnfinder and the two pipeline judges (rejected candidates scoring at least 0.1
   included), with authorships, contexts and production's main subjects pre-filled. Use it to see what the draft dropped.

Steps:

1. Create a Label Studio project with `eval/labelstudio/config-live.xml` and import `eval/work/live-tasks.json`.
2. In each task, start from the **draft** prediction ("Add as annotation"), check it against the text and the notes, fix,
   submit. A draft accepted unchanged imports without errors (checked with `ls-import --strict`).
3. Export the project as JSON to `eval/work/ls-export-live.json`, then
   `ls-import --export eval/work/ls-export-live.json --manifest eval/corpus/live/manifest.tsv --out eval/corpus/live/gold.jsonl.gz`
   (with `FINDER_DICTIONARY` set for context ranks) and commit the gold.

**Status (2026-12-05):** the gold is imported, 1213 names, 63 acts, 162 context ranks, 197 authorships and 393
main-subject names. Names and acts are checked by hand. Authorships, contexts and main subjects are not: they are the
draft's, and in 88 documents the main subjects are still production's pre-fill. Read the authorship and contexts rows of
a report as indicative only, and do not tune salience on these main subjects.

Two conventions the reviewers could not settle were decided on 2026-12-02 and are applied in the drafts (GUIDELINES §2):
"Candidatus" or "Ca." stays out of the span (‘Candidatus Liberibacter asiaticus’ is tagged `Liberibacter asiaticus`; it is
the name's status, not part of it), and a pathotype label that is a genus ("M. oryzae Triticum") is neither part of the
span nor tagged on its own. Decided on 2026-12-03: an autonym printed with the species' authorship before "var." is one
`Name` region with that authorship inside and no `Authorship` region ("F. intumescens (Lehm. & Linden.) Lehm. & Lindenb.
var. intumescens", garrulus:111534); `ls-import` stores the name without it. Decided on 2026-12-05: ICTV virus names are
tagged like any other taxon name ("Baculovirus", garrulus:68043), virus abbreviations such as "SARS-CoV-2" are not.
