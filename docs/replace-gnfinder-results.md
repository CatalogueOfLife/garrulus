# Replacing gnfinder: results

Measurements for `docs/superpowers/specs/2026-12-01-replace-gnfinder-design.md`, phase by phase. Names F1 is STRICT for mode
A (spans), per document for mode B. Differences come from `eval compare`: paired bootstrap over documents, 10,000
resamples, 95% interval. Reports are in `eval/reports/2026-12-01-pipeline-<label>-*`. The configs are in `eval/configs/`.

## Phase 0 (2026-12-01): what gnfinder adds

The variants:
- `base`: today's pipeline (`pipeline-defaults.json`, gnfinder v1.5.0). It reproduces the 2026-11-29 reports to within
  .002. Curated test has 71 documents now, because OpenAlex changed one more abstract.
- `nognf`: the same pipeline without the GNFINDER generator, judge retrained with `train-judge` on the dev splits
  (`eval/configs/nognf.json`: bias 2.943, threshold 0.65).
- `ceiling` and `ceiling-nognf`: judge bias 50, so every candidate is accepted. Their recall is the most the candidates
  allow.

### Names F1, base against nognf

| Target | base | nognf | Difference [95% interval] | Verdict |
|---|---:|---:|---|---|
| curated dev (29) | .932 | .924 | -.008 [-.021, +.003] | no significant difference |
| Pensoft dev A (100) | .953 | .936 | -.016 [-.024, -.009] | worse |
| Pensoft dev B (97) | .856 | .821 | -.035 [-.053, -.018] | worse |
| curated test (71) | .883 | .832 | -.051 [-.098, -.003] | worse |
| Pensoft test A (200) | .951 | .943 | -.008 [-.013, -.003] | worse |
| Pensoft test B (196) | .793 | .767 | -.026 [-.037, -.012] | worse |

### Where gnfinder's contribution lies

Almost all of it is in **uninomials**. Uninomial recall on test, base against nognf:

| Target | base | nognf |
|---|---:|---:|
| curated | .766 | .584 |
| Pensoft A | .899 | .873 |
| Pensoft B | .798 | .610 |

Binomials and trinomials hardly move (Pensoft test A binomial F1 .987 → .984; trinomials .722 → .725). Abbreviations
lose a little recall (Pensoft A .957 → .944).

Without gnfinder, the names of binomials and trinomials are more often correct (Pensoft test A: .979 → 1.000 and .967 →
1.000). gnfinder's names drop the subgenus (ADR-0003).

### Recall ceilings (dev)

| Target | base ceiling | nognf ceiling | base actual | nognf actual |
|---|---:|---:|---:|---:|
| curated | .976 | .966 | .907 | .893 |
| Pensoft A | .970 | .958 | .952 | .925 |
| Pensoft B | .875 | .868 | .853 | .780 |

gnfinder's candidates add only about one point of reachable recall. Without it, the trained judge loses much more
(Pensoft dev A: 2.7 points of recall; dev B: 7.3 points). **gnfinder's value is its odds as evidence, mostly for lone
uninomials, rather than the candidates it proposes.** A replacement therefore has to supply that evidence:
- the word model (Phase 2);
- context and document support (Phase 3).

A dictionary-free generator (Phase 1) is still needed for the names COL lacks.

### Names COL does not know (`gap`, dev)

- **curated:** 4 of 130 non-abbreviated gold names (3.1%) start with a word COL knows as neither genus nor uninomial.
  gnfinder finds none of them.
- **Pensoft:** 712 of 19,290 (3.7%).
  - gnfinder finds 433 of them with the exact span; the pipeline finds 256.
  - They are new genera (Pseudohyhodermella, Neopalmiascoma, Longipediperdon) and higher taxa absent from the COL XR as
    uninomials (Xylariomycetidae, Stylommatophora, Spirobolida, Arthropleona, Pezizomycotina, Bacillariophyta,
    Harpacticoida).
  - The list also holds artefacts of the measure: gold texts that start with an epithet or a two-letter abbreviation.
  - A grep of the XR `NameUsage.tsv` finds none of Bacillariophyta, Pezizomycotina, Stylommatophora or Harpacticoida.
    Widening the dictionary (for example with IRMNG) would reach part of this. Measured again in Phase 2.

### Absorbed names

Gold names inside a longer rejected candidate:
- Pensoft test A: 157 with gnfinder, 127 without (of 39,195 gold names: 0.4% and 0.3%);
- Pensoft dev A: 116 and 129;
- curated: 0.

Well below the 1% at which the plan adds a fallback for absorbed spans.
