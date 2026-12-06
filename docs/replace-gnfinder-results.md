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

## Phases 2 and 3 (2026-12-02): single-word evidence

The plan `docs/superpowers/plans/2026-12-01-replace-gnfinder-evidence.md` added the evidence for single words that
gnfinder's odds supplied, then targeted fixes driven by the error diffs against base-g.

### Each variant in turn

Every variant has SHAPE instead of GNFINDER and is retrained on dev. The table gives names F1 (dev and test means are
over the three targets: curated, Pensoft A, Pensoft B).

| Variant | Adds | Dev | Dev mean | Test | Test mean |
|---|---|---|---:|---|---:|
| base (today) | – | .932 .953 .856 | .9135 | .883 .951 .793 | .8754 |
| base-g | the grammar, with gnfinder | .932 .954 .856 | .9143 | .884 .955 .794 | .8774 |
| shape-p1c | SHAPE, no new evidence | .917 .937 .838 | .8973 | .836 .941 .777 | .8512 |
| evidence-p2 | context, document evidence, lexicons | .935 .939 .858 | .9106 | .880 .944 .800 | .8745 |
| evidence-p3 | abbreviated subgenus, acronyms, rankWordAgrees | .935 .942 .854 | .9103 | .880 .946 .796 | .8743 |
| evidence-p4 | unknown lone words only with context | .932 .948 .853 | .9110 | .873 .950 .796 | .8731 |
| evidence-p5 | italic acronyms, properNounBefore (threshold 0.2) | .959 .942 .852 | .9176 | .874 .936 .791 | .8672 |
| evidence-p7 | threshold out of fold, targets weighted by documents (0.5) | .932 .951 .855 | .9126 | .874 .951 .798 | .8740 |
| evidence-p8 | document support for multi-word names (0.45) | .934 .953 .854 | .9138 | .876 .952 .797 | .8749 |
| evidence-p9 | exampleCueBefore | .934 .953 .854 | .9139 | .876 .952 .797 | .8749 |

### evidence-p9 against today's production (base)

None of the test differences is significant:

| Test target | Difference | 95% interval |
|---|---:|---|
| curated | -.007 | [-.033, +.030] |
| Pensoft A | +.001 | [-.006, +.008] |
| Pensoft B | +.004 | [-.005, +.015] |

The test mean is .8749 against .8754.

- **The replacement gate is not passed yet.** Its first condition holds: no test target is significantly worse. Its second
  does not: the mean is .0005 below today's.
- **Against base-g**, the grammar with gnfinder, the mean is .0025 lower, again with no target significantly worse.
- **The curated test deficit is concentrated in one document**, a bacterial classification (doi:10.1007/s00709-019-01442-7)
  with dozens of lone genera in "e.g." lists. `exampleCueBefore` did not move it.

### What gnfinder still adds (base-final)

`base-final` is today's production config with gnfinder, plus everything this branch added: the grammar, the evidence
features and the new threshold rule. Retrained the same way, its test F1 is .895, .958 and .795 (mean .8825).

- **Against today's production:** better, with Pensoft A +.007 significant. The branch's work improves the gnfinder
  pipeline too.
- **Against evidence-p9:** gnfinder still adds a little.
  - Pensoft A: test -.006 and dev -.005, both significant.
  - Pensoft B: dev -.005, significant; test +.002, not significant.
  - Curated: test -.019, not significant.

So without gnfinder the pipeline now matches today's production. Keeping gnfinder on top of the new evidence would be
about half a point better still on the Pensoft targets.

### What the learned weights say (evidence-p4)

- **Strong negatives:**
  - place -3.0;
  - citationFollows -2.5;
  - docLowercase -2.1;
  - dictHit.NONE -2.1;
  - surname -1.5.
- **Strong positives:**
  - dictHit.UNINOMIAL +2.5;
  - shapeStrong +2.4;
  - docSupport +2.3;
  - groupWordFollows +1.2;
  - rankWordAgrees +1.0.
- **Two features came out negative, reflecting the Pensoft gold:** `classificationParens` (-0.9), because the publisher
  leaves the names in the article's own citation line untagged; and `newActFollows` (-0.75).

### Training

- **The threshold.** train-judge swept the threshold on the training documents with an equal-weight mean over the three
  targets. For evidence-p5 that chose 0.2: the 29 curated dev documents gained .027 F1, while Pensoft lost precision (test
  A -.013).
- **Out of fold alone (c2ec278) still chose 0.2.** So the cause is the equal weights, not in-sample overfitting.
- **Weighted by documents (c113c83),** so that every training document counts the same, dev prefers 0.5 (.907 against
  .906).
- **Caveat:** I had seen the test numbers of the same weights at 0.2 and 0.5 (evidence-p5, p5t) before making that
  change. The rule is justified on dev, but the choice was not blind.

### The character model

Deferred. Among the remaining single-word misses against gnfinder, words COL does not know are a minority. The misses are
mostly:
- known higher taxa in classification lists and citation lines;
- unknown tribes and subfamilies the suffix rules already propose.

The plan's rule (more than a third unknown) is not met on the samples read.

## Phase 4 (2026-12-02): more training data

- **The train split:** 600 CC-BY Pensoft articles from 2018 on (`eval/corpus/pensoft-train-manifest.tsv`; the gold, 16 MB,
  is in `eval/work/pensoft-train`). It shares no DOI with the Pensoft or curated corpora. One article was skipped because
  its XML does not parse.
- **Abstract-only targets:** the TITLE and ABSTRACT blocks of every Pensoft document, added as extra training targets
  (`train-judge --abstracts`).
- **The fit:** about 240,000 judged candidates from 1,526 documents (variants included).

### The training variants

| Variant | Training | Threshold | Test curated | Test Pensoft A | Test Pensoft B | Test mean |
|---|---|---:|---:|---:|---:|---:|
| base (today) | – | 0.45 | .883 | .951 | .793 | .8754 |
| evidence-p9 | dev only | 0.45 | .876 | .952 | .797 | .8749 |
| evidence-p10 | dev + train, abstracts, pooled fit | 0.50 | .852 | .958 | .797 | .8688 |
| evidence-p11 | dev + train, abstracts, `--balance` | 0.55 | .868 | .958 | .796 | .8736 |
| base-final (gnfinder) | dev only | 0.40 | .895 | .958 | .795 | .8825 |

- **More Pensoft data improves Pensoft.** evidence-p11 is significantly better than today's production on Pensoft test A
  (+.007 [+.001, +.013]), and better than evidence-p9 (+.006).
- **It costs curated.** The pooled fit follows the Pensoft conventions and loses curated test F1: evidence-p10 is -.031
  against base and -.025 against p9, neither significant. With every target weighing the same (`--balance`), the 29
  curated dev documents overfit instead: dev +.033, test -.015.
- **The curated gold is the bottleneck.** It is the closest to what the index holds (abstracts from many journals and
  languages), and it has only 31 dev documents.

### Where the replacement stands

No configuration without gnfinder passes the replacement gate. The best are level with today on every test target (no
significant difference), but their test mean stays .0005 (p9) to .0018 (p11) below today's. gnfinder plus the new
evidence (base-final) is .007 above today.

Every number in this section has been looked at on test several times. Further tuning against these test splits would
start to fit them. The next real gains need new data: more curated-style gold (abstracts, several languages), or a
character model judged on new data.

## After the second review (2026-12-02)

A fresh review of Phases 2 to 4 found three problems in how the evidence was defined or trained:

1. **`newActFollows` was too loose.** Any text could stand between a word and a new-name act marker, and an author after
   an epithet counted ("Aus bus Huang, sp. nov."). Now the gap must look like an authorship: at most eight words, each
   capitalised, a year or a name particle.
2. **The lexicon held common genera.** Rana, Rosa, Canis, Felis, Viola, Lima, Mus and Iris were listed as surnames or
   places, which blocked a lone genus. `lexicon-v2` leaves out every uninomial of an accepted COL usage.
   - Generic names seen only in species rows stay in, as do synonym genera. COL has "Germany basifasciata",
     "Yunnan orbivirus" and "Linnaeus Pickering, 1861", and those words are nearly always the place or the person.
3. **The training folds split the variants of one article.** Mode A, mode B and the abstract of one article could fall in
   different folds. The fold key is now the article.

With honest folds the held-out F1 curve turned out flat: every threshold from 0.20 to 0.60 lies within 0.002. Its
maximum (0.25) is noise, and it cost precision. The threshold is now the one nearest 0.5 within one bootstrap standard
error of the best (the error is about 0.011, so 0.50 in both runs). This rule was made after seeing the test numbers of
the 0.25 runs; it can only move the threshold towards 0.5.

Both configurations were retrained once, the same way as before (dev splits only):

| Variant | Test curated | Test Pensoft A | Test Pensoft B | Test mean |
|---|---:|---:|---:|---:|
| base (today) | .883 | .951 | .793 | .8754 |
| evidence-p12 (no gnfinder) | .882 | .950 | .794 | .8752 |
| base-final2 (gnfinder + new evidence) | .893 | .957 | .796 | .8818 |

- **evidence-p12 against today:** no target differs significantly, and the mean is .0002 lower. The replacement gate
  (a higher mean) is missed by a hair: parity, not a gain.
- **base-final2 against today:** +.006 on the mean. Significantly better on dev for Pensoft A and B; on test the
  intervals touch 0.
- **base-final2 against evidence-p12:** gnfinder still adds about half a point on Pensoft. That is significant on
  Pensoft test A (+.007) and on dev for A and B.

### The decision this leaves

- **Remove gnfinder (Phase 5 with evidence-p12):**
  - Gains: one service, one Go install and the outage handling fewer, and no external dependency.
  - Accuracy: unchanged against today.
- **Keep gnfinder and adopt the new evidence (base-final2):**
  - Gains: about .006 F1, so more names found at the same precision.
  - Costs: the service stays.
- **Either way:** the grammar, the evidence features and lexicon-v2 can go into production. With gnfinder kept they only
  add.

## After fixing the curated gold (2026-12-02)

`gold-suspects` showed that the curated gold broke its own guidelines in places, and a closer look found it had been
shrinking.

- **67 fixes** (`eval/corpus/curated/gold-fixes.tsv`, applied by `gold-fix`):
  - higher taxa inside classifications were untagged against GUIDELINES §2 and §5 ("(Diptera: Culicidae)", 16
    documents);
  - names in Darwin Core fields of material citations were untagged;
  - eight further missed names were added;
  - "Virginia opossum" and "Himalaya" are no longer tagged;
  - six spans were corrected: a hybrid formula, a classification tagged as one name, three leading rank words and a
    trailing space.
- **11 documents rebased.** OpenAlex had rebuilt 11 curated abstracts since the annotation: spaces after full stops, a
  keyword line dropped. Every run left them out with a warning, so all reports since 2026-12-01 scored 71 of the 80 test
  documents (29 of 31 dev). `gold-fix --annotated` moved their annotations onto the new text; one name was lost there and
  is added back by the fix list.

The curated gold went from 860 to 912 names; test is back to 80 documents (699 names). Only the curated target changes,
since the Pensoft gold is untouched. Today's production was run from main's code on the fixed gold (`prod-g2`). Its
per-document counts were rebuilt from the report's complete error lists, because main's reports predate them.

| Variant | Test curated | Test Pensoft A | Test Pensoft B | Test mean |
|---|---:|---:|---:|---:|
| prod-g2 (today) | .927 | .951 | .793 | .8903 |
| evidence-p12 (no gnfinder) | .919 | .950 | .794 | .8877 |
| base-final2 (gnfinder + new evidence) | .937 | .957 | .796 | .8967 |

Curated test, paired bootstrap over 80 documents:

| Comparison | Difference | 95% interval | Verdict |
|---|---:|---|---|
| evidence-p12 against today | −.008 | [−.025, +.013] | no significant difference |
| base-final2 against today | +.010 | [−.015, +.030] | no significant difference |
| base-final2 against evidence-p12 | +.018 | [−.010, +.041] | no significant difference |

What this changes:

- **Without gnfinder** the finder is no longer at parity on the mean: −.0026, almost all of it on curated test. No
  target differs significantly. The replacement gate (a higher mean) is missed more clearly than before.
- **gnfinder plus the new evidence** stays the best variant, at +.0064 on the mean. On curated dev it is now
  significantly better than today (+.010, interval [+.002, +.022]).
- **The finders miss few names inside classifications** (production 9 of its 78 misses, evidence-p12 10 of 87,
  base-final2 4 of 60). Most misses on all three are lone uninomials elsewhere.
- **Both judges were trained on the old gold.** Retraining on the fixed curated dev changes 1 name and brings back 2
  documents, so little movement is expected. The live set's dev split is the bigger lever.

## Autonyms printed with the species' authorship (2026-12-03)

An autonym has no author of its own, so the species' authorship stands before its rank marker: "F. intumescens (Lehm.
& Linden.) Lehm. & Lindenb. var. intumescens" (garrulus:111534). Decided with Markus: the span runs from the genus to the
last epithet with that authorship inside, and the name leaves it out (GUIDELINES §2). Pensoft's TaxPub tags such names
the same way (46 gold names, all with the authorship inside the span), but keeps the authorship in its full names.

- **Finder:** `AuthorshipAttacher` continues a species name over its authorship ("(L.) Kuntze", "Hand.-Mazz.",
  "Keraudren", "Bojer ex Sims"), a rank marker and the epithet: always for an autonym, otherwise only with a COL epithet.
  The parser must read the authorship as the species'. An authorship after the epithet is the name's own, else the inner
  one. Candidates inside the continued span are dropped (an author read as a genus).
- **Import:** `ls-import` stores such a region's name without the inner authorship (`fullName`, main subjects, acts)
  and that authorship unless an `Authorship` region follows.
- **Scorer:** gold names are compared without such an authorship (`GoldName.scoredName`), so TaxPub's "Garcinia mangostana
  L. var. mangostana" counts as "Garcinia mangostana var. mangostana". On its own this raises Pensoft mode B slightly
  (evidence-p12 test .7938 to .7948, the `-hy2` reports).

Measured on both variants (reports `*-au-*`; mode A against `*-hy-*`, mode B against `*-hy2-*`, the same finder under the
new scorer):

| Target | evidence-p12 | base-final2 |
|---|---:|---:|
| curated dev / test A | ±0 / ±0 | ±0 / ±0 |
| Pensoft dev A | +.0002 | +.0002 |
| Pensoft test A | +.0008, better [+.0001, +.0017] | +.0008, better [+.0001, +.0016] |
| Pensoft dev B | −.0004 | −.0004 |
| Pensoft test B | +.0001 | +.0001 |

The curated gold has no such name. The Pensoft dev loss is mostly phytokeys.259.153345, where the silver gold tags
"Paraphlomis albida" and a stray "albida" in "Paraphlomis albida Hand.-Mazz. var. albida"; the other changed documents are
infraspecific names it tags as the species only ("A. exilis (Hance) Ching f. oohorae").

## A new genus introduced with its species (2026-12-04)

The work that first describes a genus must be found by that genus. "Huoella longispina n. gen. n. sp." printed the new
genus only inside the species name. Production stores one act per mention, so the finder gave the binomial one of the two
acts and lost the other, and no name carried the gen. nov. Decided with Markus: the genus word is a name of its own inside
the species name, and carries the gen. nov. (GUIDELINES §2 and §4).

- **Markers:** `ActPatterns` splits "gen. et sp. nov." (also with ssp., var. or comb.) into GEN_NOV and the species-level
  act on the same span; "n. gen. n. sp." was two markers already. "sp. nova" is a marker now (garrulus:73828).
- **Finder:** `ActTagger` gives a GEN_NOV marker right after a species name (only an authorship and punctuation between)
  to that name's genus word, a new candidate; `PipelineNameFinder` makes it a mention as confident as the species, with
  `hints.genusOf`. Prose such as "Aus bus was proposed as a new genus" makes no genus.
- **Frontend:** of two mentions that start together, the longer is shown (the species, not its genus).
- **Curated gold:** a `genus` fix tags "Azaptilia" inside "Azaptilia azapensis Vargas, gen. nov. et sp. nov." (912 to 913
  names).

Measured on both variants (reports `*-gn-*`; curated against `*-au2-*`, the previous finder on the fixed gold; Pensoft
against `*-au-*`): curated test +.0008, curated dev unchanged; Pensoft dev A −.0001, test A −.0003 (significant, both
variants), B unchanged; act scores unchanged. The Pensoft loss is the nested genera themselves: TaxPub never tags a name
inside a name, and zookeys.1291.210036 repeats "Triramidesmus kazakhstanus gen. nov. et sp. nov." in 14 figure captions.

## The live set (2026-12-06)

The live gold (`eval/corpus/live`, 196 abstracts from garrulus.app, see its README) is the first test data none of the
judges was tuned on. Its test split (98 documents, 356 names) is a plain random sample. Today's production was run from
main (b3d318f8) as a finder service (`run --finder remote:…`), with gnfinder, and scored by this branch's eval; its
curated and Pensoft reports were rerun the same way on today's gold and scorer (`2026-12-06-pipeline-prod-*`).

### Before retraining

| Variant | Live test |
|---|---:|
| production | .925 |
| evidence-p12 (no gnfinder) | .925 |
| base-final2 (gnfinder + new evidence) | .924 |

No difference is significant; the intervals are about ±.03 wide. The three share most errors: the pathotype label
"Triticum" (a genus used as a label, not tagged per GUIDELINES §2) tagged 8 times in one document, fossil pollen
form-genera COL does not hold ("Taxodiaceaepollenites", 8 names in one Chinese document), the tribe "Acanthocinini", and
"Genidens barbus pela" running into the next word. The gnfinder variants find the fossil wood genera ("Sequoioxylon")
evidence-p12 misses, and join a name to the next word more often ("Hymenoptera compared").

### Retrained with live dev

Four judges, trained like p12 and base-final2 (`train-judge --corpus curated --corpus pensoft --corpus live --mode-b`,
dev splits only), each from its base config:

- `evidence-p14`, `base-final3`: the pooled fit, as before.
- `evidence-p15`, `base-final4`: `--by-corpus`, so the gold that follows the guidelines (curated and live, 127 dev
  documents) gets its own copy of every weight. The curated copy is the judge.

In the pooled fit live dev adds about 1,300 of 62,000 to 73,000 candidates and hardly moves the weights.

| Variant | Live | Curated | Pensoft A | Pensoft B | Mean of 4 | Mean of 3 (no live) |
|---|---:|---:|---:|---:|---:|---:|
| production | .9251 | .9262 | .9507 | .7936 | .8989 | .8902 |
| evidence-p12 | .9248 | .9190 | .9505 | .7949 | .8973 | .8882 |
| evidence-p14 (pooled) | .9275 | .9190 | .9505 | .7950 | .8980 | .8882 |
| evidence-p15 (by corpus) | .9281 | .9182 | .9572 | .7946 | .8995 | .8900 |
| base-final2 | .9237 | .9370 | .9570 | .7972 | .9038 | .8971 |
| base-final3 (pooled) | .9288 | .9367 | .9583 | .7992 | .9057 | .8981 |
| base-final4 (by corpus) | .9299 | .9261 | .9621 | .7958 | .9035 | .8946 |

Paired bootstrap against production (`eval compare` on the reports, 95% intervals):

| Variant | Live | Curated | Pensoft A | Pensoft B |
|---|---|---|---|---|
| evidence-p14 | +.002 n.s. | −.007 n.s. | ±0 n.s. | +.001 n.s. |
| evidence-p15 | +.003 n.s. | −.008 n.s. [−.024, +.009] | +.007 n.s. [−.001, +.013] | +.001 n.s. |
| base-final3 | +.004 n.s. | +.010 n.s. [−.005, +.022] | +.008 better [+.002, +.013] | +.006 better [+.002, +.009] |
| base-final4 | +.005 n.s. | ±0 n.s. | +.011 better [+.007, +.016] | +.002 n.s. |

- **Without gnfinder, evidence-p15 is at parity with production.** No target differs significantly. Its mean over the
  four targets is .0006 above production's, which passes the letter of the replacement gate. Over the three old targets
  it is .0002 below. That margin is noise, and p15 was picked among four variants on these test splits.
- **The by-corpus fit, which overfit with 29 curated dev documents (evidence-p13), no longer does.** p15 is
  significantly better than p12 on Pensoft A (+.007) and equal elsewhere.
- **gnfinder plus the new evidence stays best.** base-final3 is significantly better than production on Pensoft A and B
  and +.007 on the mean of four. Against evidence-p15 it is significantly better on curated (+.019 [+.002, +.032]).
- **Live dev as training data helps little.** Every retrained judge is within .006 of its base on live test, none
  significantly.

### CPU

Each variant ran as a warmed-up finder service on the developer Mac (Apple silicon, JDK 25, `-Xmx8g`). The JVM's CPU per
workload came from its `process.cpu.time` metric. gnfinder's came from a fresh process per round, minus its idle start.
The first round after the warm-up was dropped (JIT); the rest were averaged (4 rounds of live test, 2 of Pensoft test).
Every round gave the same F1.

| Variant | Abstract (live test) | Full text (Pensoft test) |
|---|---:|---:|
| production (main, gnfinder) | 6.1 ms | 90 ms |
| evidence-p12 (no gnfinder) | 4.3 ms (−30%) | 103 ms (+15%) |
| base-final2 (gnfinder + new evidence) | 7.3 ms (+20%) | 113 ms (+25%) |

- gnfinder itself costs about 1 ms per abstract and 13 ms per article; most of the CPU is our own Java stages.
- Without gnfinder an abstract is cheaper and a full text dearer: the SHAPE scan costs more on long texts than gnfinder.
- The retrained judges change weights only, so their CPU equals their base's.
- At these rates 5 million abstracts take 6 to 10 CPU-hours and 100,000 full-text articles 2.5 to 3 hours: CPU does
  not decide the question.
- Start-up is 4.6 s CPU for all three, nearly all of it the dictionary.

### The decision, with the live set

- **Remove gnfinder:** evidence-p15. Parity with production on all four targets, one service fewer, 30% less CPU per
  abstract.
- **Keep gnfinder:** base-final3. About +.007 F1 over production, significant on Pensoft, at 20 to 25% more CPU.
- The live test split has now been scored by seven variants. Further tuning against it would start to fit it.

**Decided 2026-12-06 (Markus):** keep gnfinder and go with base-final3. Its judge is now `pipeline-defaults.json`
(ADR-0011); SHAPE stays off and Phase 5 is not done.
