# ADR-0011: gnfinder kept, with our own name grammar, evidence and judge

Date: 2026-12-06. Status: accepted.

## Context

The branch `replace-gnfinder` set out to replace gnfinder with a name finder of our own in finder-core
(`docs/archive/specs/2026-12-01-replace-gnfinder-design.md`). It built a name grammar shared by the generators, a
dictionary-free generator of name-shaped spans (SHAPE), context and document evidence for the judge, a lexicon of author
surnames and places, and better training data, then measured every step against today's finder. The measurements are in
`docs/archive/replace-gnfinder-results.md`; its last section covers the live set (196 abstracts drawn from garrulus.app and
annotated by hand), whose test split no judge had been tuned on.

Names F1 on the four test targets, today's finder (main, with gnfinder) against the two candidates:

| Finder | Live | Curated | Pensoft A | Pensoft B | Mean |
|---|---:|---:|---:|---:|---:|
| today | .925 | .926 | .951 | .794 | .8989 |
| without gnfinder (`evidence-p15`) | .928 | .918 | .957 | .795 | .8995 |
| gnfinder kept (`base-final3`) | .929 | .937 | .958 | .799 | .9057 |

Without gnfinder the finder is at parity with today: no target differs significantly. With gnfinder kept it is better,
significantly so on Pensoft A and B. gnfinder costs about 1 ms of CPU per abstract and 13 ms per full-text article; the
whole finder with gnfinder and the new evidence costs 20 to 25% more CPU than today's, which is small in absolute terms.

## Decision

Markus decided on 2026-12-06: **keep gnfinder** and adopt everything else the branch built, with the judge `base-final3`.

- **gnfinder stays a generator** (`GNFINDER`), with its service, its outage handling and ADR-0003 unchanged.
- **The judge** in `pipeline-defaults.json` is `eval/configs/base-final3.json`: bias, threshold 0.5 and 40 weights, fitted
  by `train-judge --corpus curated --corpus pensoft --corpus live --mode-b` on the dev splits (the pooled fit).
- **New in the finder:**
  - the name grammar: interposed qualifiers, infrageneric ranks, named hybrids, a word split by a line-break hyphen;
  - an autonym printed with the species' authorship is one name;
  - a new genus introduced with its species ("n. gen. n. sp.") is a name of its own;
  - the judge features for context (citation, initial, group word, new act, classification parentheses, example cue,
    proper noun before);
  - document evidence (the word vouched for elsewhere, or used in lower case there);
  - the `lexicon-v2` resource of author surnames and places.
- **SHAPE stays in the code, off in the defaults** (`enabledGenerators` has no `SHAPE`). It is measured and documented,
  and the obvious starting point if gnfinder has to go later.
- **Phase 5 of the design (deleting gnfinder) is not done.**

## Consequences

- **The finder's `configHash` changes** (the judge and the `lexicon` key). The first indexer start after the deploy
  enqueues `REPROCESS_NAMES {"all":true}` and names every work again.
- **Backfill timing:** the full 2000-to-now backfill should start after this is deployed, else those works are named
  twice.
- **Deployment is unchanged:** the gnfinder unit, `GNFINDER_URL` and the deploy repo stay as they are.
- **The live test split has been scored by seven variants.** It no longer works as an untouched check for further tuning.
