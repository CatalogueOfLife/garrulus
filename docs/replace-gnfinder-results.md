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

## Phase 1 (2026-12-01): the grammar and the SHAPE generator

The variants:
- `shape-p1`: SHAPE instead of GNFINDER, judge retrained (`eval/configs/shape-p1.json`).
  - It was significantly worse than `nognf` on curated dev (-.012, 3 names), which tripped the plan's gate.
  - The error diff showed defects of the new generator:
    - names above genus extended by the next word ("Lepidoptera larva", "Tetrigidae genome", "Broscini genus");
    - science words that COL lists as epithets ("Xylochrysis clade", "Pediciinae larvae");
    - `shapeStrong` vouching for ambiguous genera ("The habitus").
  - Fixed test-first in 6ebb153.
- `shape-p1b`: the fixed generator, judge retrained (`eval/configs/shape-p1b.json`: bias -2.814, threshold 0.55;
  `shapeStrong` +2.98, `shapeLatinEpithet` -0.62).

### Names F1

| Target | base | nognf | shape-p1b | vs nognf [95% interval] | vs base [95% interval] |
|---|---:|---:|---:|---|---|
| curated dev | .932 | .924 | .917 | -.007 [-.017, .000] n.s. | -.016 [-.033, -.002] worse |
| Pensoft dev A | .953 | .936 | .938 | +.002 [-.003, +.006] n.s. | -.015 [-.022, -.008] worse |
| Pensoft dev B | .856 | .821 | .837 | +.017 [+.002, +.037] better | -.018 [-.031, -.007] worse |
| curated test | .883 | .832 | .834 | +.002 [-.003, +.009] n.s. | -.049 [-.096, -.000] worse |
| Pensoft test A | .951 | .943 | .941 | -.002 [-.008, +.003] n.s. | -.010 [-.018, -.002] worse |
| Pensoft test B | .793 | .767 | .775 | +.009 [+.001, +.016] better | -.017 [-.028, -.005] worse |

Mean dev F1 is .8973 for shape-p1b and .8937 for nognf, so the gate passes and Phase 2 goes ahead.

### What moved

- **Trinomials gain the most**, from the grammar: Pensoft test A trinomial F1 .722 → .901 (recall .576 → .828).
  These are "Trimeresurus cf. stejnegeri", "Lepiota sect. Lepiota", "Salix × fragilis" and the like.
- **Uninomials remain the gap to gnfinder:**

  | Target | base | shape-p1b |
  |---|---:|---:|
  | curated test | .770 | .649 |
  | Pensoft test A | .894 | .864 |
  | Pensoft test B | .822 | .751 |

  The names gnfinder's odds rescued:
  - lone known genera and higher taxa in running text ("Cortinarius is the largest genus", "small Diptera", "Hypocreales");
  - new genera before their act ("Serralanguria Huang gen. nov.").

  The false positives SHAPE adds:
  - person names before a year or after an initial ("Sander 1985", "H. Milne Edwards", "Meigen, 1818");
  - places ("Namibia", "Pilbara", "Murcia");
  - capitalised description terms at the start of a sentence ("Peridium", "Calyx", "Paratype").
- **The Pensoft gold is inconsistent on infrageneric names.** It tags "Lepiota sect. Lepiota" and "Monstera sect.
  Monstera" as one name, but "Dryopteris sect. Splendentes", "Mycena sect. Pterigenae" and "Cortinarius subg.
  Cortinarius" as the genus alone. The 50 INFRAGENERIC false positives of Pensoft test A (shape-p1b) do not come from
  that: nognf, which predates the grammar change, already has 45 (base 1). They are mostly a word followed by a word in
  parentheses that the dictionary generator reads as a genus and subgenus ("Wamba (Kwilu)"); gnfinder's names used to
  cover these spans.
- **Absorbed names are back to base levels** (Pensoft test A 167 against base 157).
- **Speed:** the eval runs take as long as with gnfinder (11 to 16 s per target), with no gnfinder service.

### Re-baseline after the branch review (2026-12-02)

The review found that `base` and `nognf` predate the grammar change of Task 1.1, which also changes the dictionary and
italic generators. A shape-p1b gain over them could therefore be the grammar's, not SHAPE's.

The review fixes (700df53) also tightened SHAPE:
- `shapeStrong` needs COL epithets that are no common words;
- unknown Latin-shaped epithets only in en, de, fr, es, pt or unknown-language documents;
- more science words.

Re-measured on the current code, with every judge retrained:
- `base-g`: today's production config (gnfinder), current grammar, same weights as `base`;
- `nognf-g`;
- `shape-p1c`.

| Target | base → base-g | nognf-g → shape-p1c | base-g → shape-p1c |
|---|---|---|---|
| curated dev | +.000 n.s. | -.007 [-.017, .000] n.s. | -.016 worse |
| Pensoft dev A | **+.002 better** | -.001 n.s. | -.017 worse |
| Pensoft dev B | **+.001 better** | **+.016 better** | -.019 worse |
| curated test | +.001 n.s. | +.004 n.s. | -.048 [-.095, +.000] n.s. |
| Pensoft test A | **+.004 better** | -.006 [-.011, -.001] worse | -.014 worse |
| Pensoft test B | **+.001 better** | **+.009 better** | -.017 worse |

- **The grammar is a gain on its own, with gnfinder as well.** base-g is significantly better than base on all Pensoft
  targets.
- **SHAPE against the plain ablation on the same grammar** is better on mode B (dev and test), level on curated and
  Pensoft dev A, and slightly worse on Pensoft test A. Mean dev F1: .8973 (shape-p1c) against .8948 (nognf-g). The gate
  passes.
- **base-g is now the reference of the replacement gate.** The gap is test -.048 / -.014 / -.017.

### Consequences for Phase 2 and 3

The remaining gap is the evidence for single words. Ranked by what the error lists show, the evidence still missing is:
1. **Context:**
   - a citation or year follows (author, not taxon);
   - an initial comes before;
   - a new-name act follows a uninomial ("gen. nov.");
   - a cue word: "genus", "species of", "X clade", "X species".
2. **Document support:**
   - the word is the genus of a binomial or italic elsewhere in the document;
   - the word also occurs in lower case elsewhere in the document ("peridium").
3. **Lexicons as negatives:** taxonomic author surnames (from COL authorships) and places (GeoNames).
4. **A character model** for unknown words (new genera against surnames and places). It is less urgent than 1 to 3.
