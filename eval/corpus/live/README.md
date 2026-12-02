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
