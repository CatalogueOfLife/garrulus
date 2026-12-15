# Replace gnfinder: single-word evidence (Phases 2 and 3) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the judge the evidence for single words that gnfinder's odds used to supply, and close the gap that
`docs/archive/replace-gnfinder-results.md` (Phase 1) measured. On test, shape-p1b against base is -.049 (curated), -.010
(Pensoft A) and -.017 (Pensoft B), almost all of it in uninomials.

**Architecture:** Three kinds of evidence, all as new judge features. They follow the existing path `CandidateFeatures` →
`FeatureExtractor` → `ThresholdJudge.FEATURES`/`vector` → `train-judge`.
1. **Context around the span (Task 1):** citation after it, initial before it, group word after it, new-name act after
   it, classification parentheses around it.
2. **Document evidence (Task 2):** the word appears elsewhere in the document as the genus of a vouched name, or in
   lower case.
3. **Lexicons (Task 3):** taxonomic author surnames from the COL XR, and GeoNames places. Both live in one versioned,
   committed resource that the config names.

Task 4 retrains and measures. The spec's character model for unknown words is deferred: Task 4 decides from the error
lists whether it is still needed. That is a ruling against the spec's order, taken because the Phase 1 error lists
point at context first.

**Tech Stack:** Java 25, Maven, JUnit 5 + AssertJ; fastutil (already in finder-core) for hashed word sets.

**Spec:** `docs/archive/specs/2026-12-01-replace-gnfinder-design.md`, Design 2 and 3, Phases 2 and 3. Previous plan:
`docs/archive/plans/2026-12-01-replace-gnfinder.md`. Results so far: `docs/archive/replace-gnfinder-results.md`.

**Paths:** as in the previous plan: `FC`, `FT`, `EV`, `ET`.

## Global Constraints

- The Global Constraints of the previous plan hold.
- The GNFINDER path still runs. `pipeline-defaults.json` stays unchanged; experiments run from `eval/configs/*.json`.
- **New features are computed for every config**, with or without SHAPE. The judge learns their weights; a weight not
  given is 0, so the production config's scores do not change.
- No network at finder runtime. Lexicon data is built offline by an eval command and committed as a resource.
- Data licences: COL XR (CC BY 4.0) and GeoNames (CC BY 4.0) need NOTICE entries next to the resource.

## Review Focus

1. **A genus followed by its authorship is not a citation.** "Pilumnus Leach, 1816" keeps `citationFollows` false for
   "Pilumnus", while "Meigen, 1818" and "Sander 1985" set it. Pinned in Task 1.
2. **Document support must not count the candidate itself.** A lone italic "Carabus" is not its own support. Pinned in
   Task 2.
3. **A lower-case occurrence inside a name does not count.** "nigrus" in "Carabus nigrus" is no lower-case use of a
   capitalised word "Nigrus". Pinned in Task 2.
4. **Every lexicon word that is also a COL genus still has to work.** "Carabus" in a surname list must not stop
   "Carabus nigrus"; the lexicon features apply to the candidate's first word, and the judge weighs them. Pinned in
   Task 3.
5. **A missing or damaged lexicon resource fails at start, naming the file**, never silently as an empty lexicon.
   Pinned in Task 3.

---

### Task 1: Context features

**Files:**
- Create: `FC/pipeline/Citations.java`.
  - It holds the YEAR and CITATION patterns moved out of `AbbreviationExpander:51-58`.
  - It offers `static boolean citationFollows(int[] cps, int end)`.
  - `AbbreviationExpander` uses it.
- Modify: `FC/pipeline/CandidateFeatures.java`.
  - Add `boolean citationFollows, boolean initialBefore, boolean groupWordFollows, boolean newActFollows, boolean classificationParens` as the last components.
  - The old constructors set them false.
- Modify: `FC/pipeline/FeatureExtractor.java`, `FC/pipeline/ThresholdJudge.java` (features and vector, Javadoc).
- Test: `FT/pipeline/CitationsTest.java`, `FT/pipeline/FeatureExtractorTest.java`, `FT/pipeline/ThresholdJudgeTest.java`.

**Interfaces:**
- Produces five judge features (0 or 1). Each is defined on the candidate span `[start, end)` and its block's code
  points:
  - `citationFollows`: `Citations.citationFollows(cps, end)` is true, i.e. the CITATION pattern matches at `end`.
    Examples: ", 1818", " 1985", " et al.", " & ".
  - `initialBefore`: right before the span stand a capital letter, a dot and whitespace ("H. Milne", "J.-P. Smith").
    Initials joined by dots count ("C.Y. Wu"). An abbreviated genus is no initial before an epithet: the feature applies
    only to candidates whose first token is not an abbreviation.
  - `groupWordFollows`: the next word after whitespace is in `FeatureExtractor.GROUP_WORDS`, compared case-insensitively:
    `species, spp, sp, genus, genera, clade, clades, group, complex, taxa, lineage, lineages, fungi, larvae, populations, specimens, sequences, strains, isolates, members, subgenus, section, sect`.
  - `newActFollows`: an `ActPatterns` marker of a new-name act starts within `actMaxDistance` (40) code points after
    `end`.
    - The acts: `SP_NOV, SSP_NOV, VAR_NOV, GEN_NOV, SUBGEN_NOV, FAM_NOV, HIGHER_NOV, COMB_NOV, NOM_NOV, STAT_NOV`.
    - The text between may hold only letters, whitespace, `.,&'’()-` and digits (an authorship), no `;` or `:`.
    - Examples: "Serralanguria Huang gen. nov.", "Longipediperdon gen. nov.".
    - `FeatureExtractor` needs `actMaxDistance`. Give it a constructor parameter, which `PipelineNameFinder` passes from
      the config; the existing two-argument constructor uses 40.
  - `classificationParens`: the span lies inside one pair of parentheses of the same block.
    - The content between them, besides the span, holds only letters, whitespace, `,`, `:` and `;`, and at least one
      `,` or `:`.
    - Every word in it is capitalised.
    - Examples: "(Hypocreales, Nectriaceae)", "(Crustacea: Mysida)". Not "(Fig. 1, Table 2)" (digits), not "(see Smith)".

- [ ] **Step 1: Write the failing tests.**

```java
// CitationsTest
assertThat(Citations.citationFollows(cps("Meigen, 1818 described"), 6)).isTrue();
assertThat(Citations.citationFollows(cps("Sander 1985"), 6)).isTrue();
assertThat(Citations.citationFollows(cps("Hyde et al. 2020"), 4)).isTrue();
assertThat(Citations.citationFollows(cps("Pilumnus Leach, 1816"), 8)).isFalse();
assertThat(Citations.citationFollows(cps("Carabus nigrus"), 7)).isFalse();
// FeatureExtractorTest (one assertion block per feature, true and false case each)
"Bremer and Sander 1985"                  -> Sander: citationFollows
"Pilumnus Leach, 1816"                    -> Pilumnus: !citationFollows, authorshipFollows unchanged
"H. Milne Edwards, 1830"                  -> Milne: initialBefore;  "C. nigrus" -> !initialBefore
"Pestalotiopsis fungi are"                -> groupWordFollows; "Carabus nigrus" -> !groupWordFollows
"Serralanguria Huang gen. nov."           -> newActFollows; "Carabus; gen. nov." -> !newActFollows
"(Hypocreales, Nectriaceae)"              -> both: classificationParens; "(Fig. 1, Table 2)", "(see Smith)" -> false
// ThresholdJudgeTest
assertThat(ThresholdJudge.FEATURES).contains("citationFollows", "initialBefore", "groupWordFollows", "newActFollows",
    "classificationParens");
```

- [ ] **Step 2: Run them and see them fail.**
  `.superpowers/bin/mvnw.sh -B -q -pl finder-core -am test -Dtest='CitationsTest,FeatureExtractorTest,ThresholdJudgeTest' -Dsurefire.failIfNoSpecifiedTests=false`

- [ ] **Step 3: Implement as specified under Interfaces.** `AbbreviationExpander` calls `Citations.citationFollows`
  instead of its own pattern, with no change in its behaviour; its tests stay green.

- [ ] **Step 4: Run the tests again; expect PASS.** Then `-pl finder-core -am verify` is green.

- [ ] **Step 5: Commit.** `feat(finder): context features for single words (citation, initial, group word, new act, classification)`

### Task 2: Document evidence

**Files:**
- Create: `FC/pipeline/DocumentEvidence.java`.
- Modify: `FC/pipeline/FeatureExtractor.java` (takes a `DocumentEvidence`), `FC/pipeline/PipelineNameFinder.java` (builds
  it in `prepare` before the features), `CandidateFeatures`, `ThresholdJudge`.
- Test: `FT/pipeline/DocumentEvidenceTest.java`, `FT/pipeline/PipelineNameFinderTest.java`.

**Interfaces:**
- Produces: `static DocumentEvidence DocumentEvidence.of(Document doc, List<ParsedCandidate> parsed)`.
- Produces: `boolean supported(ParsedCandidate c)`. True if the candidate is one word and that word occurs elsewhere in
  the document as one of:
  - the first word of a multi-word, non-abbreviated parsed candidate whose `exactGenerators` include ITALIC or
    TAXON_MARKUP, whose `dictHit` is BINOMIAL, or whose `shapeStrong` feature is true;
  - an ITALIC or TAXON_MARKUP one-word candidate at another span.
- Produces: `boolean lowercaseElsewhere(ParsedCandidate c)`. True if the candidate is one word and its lower-cased form
  occurs as a token of the document that is written in lower case. Tokens that lie inside a parsed multi-word candidate
  do not count.
- Produces judge features `docSupport` and `docLowercase` (0 or 1). `FeatureExtractor(Document, int, DocumentEvidence)`;
  the old constructor uses an empty evidence.
- The evidence is built from raw generator evidence only, never from judge output, so training sees the same values as
  production.

- [ ] **Step 1: Write the failing tests.**

```java
// DocumentEvidenceTest (candidates built as in FeatureExtractorTest)
doc "Pilumnus is large. We list Pilumnus vespertilio (italic)." -> supported(lone "Pilumnus") true
doc "Pilumnus is large."                                            -> supported false
doc "*Pilumnus* is large."  (the only occurrence, italic)           -> supported false (itself)
doc "Peridium black. The peridium is thick."                       -> lowercaseElsewhere("Peridium") true
doc "Nigrus is a word; Carabus nigrus here."                       -> lowercaseElsewhere("Nigrus") false ("nigrus" inside a candidate)
// PipelineNameFinderTest: the prepared features of a lone genus carry docSupport when a binomial of it is in the document
```

- [ ] **Step 2: Run them and see them fail.**

- [ ] **Step 3: Implement.**
  - Index the evidence once per document: hash sets of words, and per word the spans that support it.
  - In `prepare`, build it after parsing and before the features. Both counts (supported, lowercase) use the parsed
    candidates of the masked document.

- [ ] **Step 4: Run the tests again; expect PASS.** `-pl finder-core -am verify` is green.

- [ ] **Step 5: Commit.** `feat(finder): document evidence for single words (genus elsewhere, lower-case use)`

### Task 3: Lexicons of author surnames and places

**Files:**
- Create: `FC/dict/Lexicon.java`.
  - A read-only set of 64-bit hashes per list (SURNAME, PLACE), using `ColDictionary.hash` on the cased word.
  - Binary format: magic `GLEX`, version 1, per list a count and sorted longs.
  - `static Lexicon load(String resourceName)` throws `IllegalStateException` naming the resource when it is missing or
    damaged.
  - `boolean isSurname(String w)` and `boolean isPlace(String w)`.
- Create: `FC/dict/LexiconBuilder.java`.
  - `surnamesFromNameUsage(Reader tsv)`: from `col:authorship`, `col:combinationAuthorship` and
    `col:basionymAuthorship`, the capitalised tokens of 3 letters or more, without particles (de, van, von, la, le, da,
    du, del, der, ex, in, et) and without initials. A surname must occur at least twice.
  - `placesFromGeoNames(...)`: names and ASCII names from `cities1000.txt`, `admin1CodesASCII.txt`, `admin2Codes.txt`
    and `countryInfo.txt`.
  - `write(Path)`.
- Create: `finder-core/src/main/resources/org/catalogueoflife/garrulus/finder/dict/lexicon-v1.bin`, plus its entry in the
  `NOTICE` there (COL XR CC BY 4.0 with the release key; GeoNames CC BY 4.0, retrieval date).
- Modify:
  - `FC/pipeline/PipelineConfig.java`: a new config key `lexicon` (resource name, default `lexicon-v1`), part of
    `configHash`; `pipeline-defaults.json` gets `"lexicon": "lexicon-v1"`;
  - `CandidateFeatures`, `FeatureExtractor`, `ThresholdJudge`;
  - `PipelineNameFinder` (loads the lexicon of the config once per finder).
- Modify: `EV/EvalCli.java`, a new `build-lexicon --xr <zip> --geonames <dir> --out <file>` command.
- Test: `FT/dict/LexiconTest.java`, `FT/dict/LexiconBuilderTest.java`, `FT/pipeline/FeatureExtractorTest.java`.

**Interfaces:**
- Produces judge features `surname` and `place` (0 or 1): the candidate's first word, unless it is an abbreviation, is
  in the list.
- `Lexicon.EMPTY` exists for tests and the two-argument `FeatureExtractor` constructor only.

- [ ] **Step 1: Write the failing tests.**
  - A builder round trip: write, load, the words present, other words absent.
  - The particle and initial rules: "de Candolle" gives "Candolle"; "L." gives nothing.
  - A surname seen once is dropped.
  - Loading a missing resource fails with its name in the message.
  - A feature test: "Sander 1985" sets `surname` when the lexicon has Sander; "Carabus nigrus" with Carabus in the
    surname list still sets `surname` on the span. The judge weighs it, and the test documents that the feature does
    not block the candidate.

- [ ] **Step 2: Run them and see them fail.**

- [ ] **Step 3: Implement.** Then build the resource:
  1. Download GeoNames `cities1000.zip`, `admin1CodesASCII.txt`, `admin2Codes.txt` and `countryInfo.txt` into
     `eval/work/geonames/`. The host is download.geonames.org; declare it on the command.
  2. Run `build-lexicon` with `eval/work/xr_latest_coldp.zip`.
  3. Commit the resource only if it stays under 8 MB; else keep cities of 15,000 people or more and say so in the NOTICE.

- [ ] **Step 4: Run the tests again; expect PASS.** The full build is green.

- [ ] **Step 5: Commit.** `feat(finder): author surname and place lexicons as judge features`

### Task 4: Retrain, measure, decide

**Files:** `eval/configs/evidence-p2.json`, `docs/archive/replace-gnfinder-results.md` (section "Phases 2 and 3"), new reports.

- [ ] **Step 1: Train and measure.** Install the jars, then run `.superpowers/bin/phase1.sh evidence-p2 evidence-p2`.
  `evidence-p2.json` starts as `shape-p1b.json`'s `enabledGenerators` only. Also run a `base-p2` variant: the
  production config with the new features, retrained. It answers whether gnfinder plus the new evidence would be
  better still, and puts gnfinder's own margin in perspective.
- [ ] **Step 2: Error diff.** `lost.py base evidence-p2` on curated test and Pensoft dev A: which single-word errors
  remain.
- [ ] **Step 3: Write the results section.**
  - P/R/F1 and the intervals against base and shape-p1b.
  - The learned weights of the new features.
  - The decision on the character model: needed if more than a third of the remaining uninomial false negatives on
    Pensoft dev are words COL does not know.
- [ ] **Step 4: Commit.**
- [ ] **Step 5: Gate for the next plan (the train split and the removal).**
  - **Replacement gate:** evidence-p2 against base passes when, on every test target, the 95% interval's upper bound
    is ≥ 0 and the mean test F1 is higher.
  - **If it passes:** plan Phase 4 (train split) as a refinement, and Phase 5 (removal).
  - **If it does not:** Phase 4 (more training data) and the character model come first.
