# Replace gnfinder: Phase 0 and Phase 1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** First, measure exactly what gnfinder contributes today: a baseline with per-document counts, an ablation without
gnfinder, the candidate recall ceiling, and the COL coverage gap. Then add our own `SHAPE` generator on an extended name
grammar, and measure it against both.

**Architecture:**
- The eval harness learns three things: per-document counts, a paired bootstrap `compare` command, and a `gap` command.
- `NameShape.follow`, the span walker that the dictionary and italic generators already share, learns qualifiers,
  infrageneric ranks and hybrids.
- A new `ShapeGenerator` uses the same walker without requiring COL words.
- New features flow through the existing `CandidateFeatures` → `ThresholdJudge` → `train-judge` path.
- Experiments run from committed `FINDER_CONFIG` files. `pipeline-defaults.json` does not change in this plan.

**Tech Stack:** Java 25, Maven, JUnit 5 + AssertJ, picocli (eval CLI), Jackson (`FinderJson`).

**Spec:** `docs/archive/specs/2026-12-01-replace-gnfinder-design.md`. This plan covers its Phase 0 and Phase 1.
Phases 2 to 5 (word model, context and document evidence, the train split, removal) get their own plan, written from the
numbers Task 1.4 produces.

**Paths:**
- `FC` = `finder-core/src/main/java/org/catalogueoflife/garrulus/finder`
- `FT` = `finder-core/src/test/java/org/catalogueoflife/garrulus/finder`
- `EV` = `eval/src/main/java/org/catalogueoflife/garrulus/eval`
- `ET` = `eval/src/test/java/org/catalogueoflife/garrulus/eval`

## Global Constraints

- **No new runtime dependency in finder-core.**
- **Offsets are code points** (ADR-0001). Never emit a name that does not point at an exact span of the source text.
- **The GNFINDER path keeps working until Phase 5.** The baseline config (`pipeline-defaults.json` with GNFINDER) must
  still run, and its results may change only through the intended grammar extensions of Task 1.1.
- **`pipeline-defaults.json` stays unchanged.** Experiment configs live in `eval/configs/*.json` (committed) and are
  passed as `FINDER_CONFIG`.
- **Tune and train on dev only.** Report test once per measured variant.
- **Mode B always runs with `--cache-only`.** The PDF cache is a symlink into the main checkout and is read-only from
  this worktree.
- **Commits:** the repo's conventional style (`feat(finder): …`, `feat(eval): …`, `docs: …`), with no mention of Claude.
- **Reports:** go to `eval/reports/` and are committed. `eval/work/` is never committed.

## Review Focus

1. **Over-long SHAPE spans swallowing a correct shorter name.** "Carabus taxa are", "Carabus was". The merger keeps the
   longest span, so these must yield "Carabus" alone. Pinned in Task 1.2.
2. **Ordinary capitalised words and acronyms as candidates.** "The", "However", "DNA", "PCR" must produce no SHAPE
   candidate; "Major" (a COL genus that is also a word) must. Pinned in Task 1.2.
3. **Non-English running text after a genus.** "Aniba es un género", "Elaeis oleifera presenta": the verb is not an
   epithet. Pinned in Task 1.2.
4. **Named hybrid vs hybrid formula.** "Salix × fragilis" is one name; "Mentha aquatica × M. spicata" is two, with the
   sign outside both. Pinned in Task 1.1 and Task 1.2.
5. **The parser dropping new grammar spans.** An infrageneric, qualified or hybrid span that name-parser cannot parse is
   silently dropped as `unparsed`. Pinned in Task 1.1 (pipeline test).

---

## Phase 0: baseline and the gap

### Task 0.1: Eval commands honour FINDER_CONFIG; `run --label`; `run` keeps rejected candidates

**Files:**
- Modify: `EV/FinderFactory.java` (add `baseConfig`)
- Modify: `EV/EvalCli.java`:
  - Tune (~288), TrainJudge (~397), LlmJudge (~486): build from `baseConfig` instead of `PipelineConfig.defaults()`.
  - Run (~580): `--label`, and `FinderOptions(true, null)` for pipeline finders.
- Test: `ET/FinderFactoryTest.java`; a new `ET/EvalCliRunTest.java` for `reportName`.

**Interfaces:**
- Produces: `static PipelineConfig FinderFactory.baseConfig(UnaryOperator<String> env)`.
- Produces: `static String EvalCli.Run.reportName(String finder, @Nullable String label)`.

- [ ] **Step 1: Write the failing tests**

```java
@Test void baseConfigReadsFinderConfig(@TempDir Path dir) throws IOException {
  Path f = dir.resolve("c.json");
  Files.writeString(f, "{\"enabledGenerators\":[\"DICTIONARY\",\"ITALIC\"]}");
  PipelineConfig c = FinderFactory.baseConfig(k -> k.equals("FINDER_CONFIG") ? f.toString() : null);
  assertThat(c.enabledGenerators()).containsExactlyInAnyOrder(Generator.DICTIONARY, Generator.ITALIC);
}
@Test void baseConfigWithoutFinderConfigIsTheDefault() {
  assertThat(FinderFactory.baseConfig(k -> null).configHash()).isEqualTo(PipelineConfig.defaults().configHash());
}
@Test void reportNameAddsTheLabel() {
  assertThat(EvalCli.Run.reportName("pipeline", "nognf")).isEqualTo("pipeline-nognf");
  assertThat(EvalCli.Run.reportName("pipeline", null)).isEqualTo("pipeline");
}
```

- [ ] **Step 2: Run them and see them fail.**
  `mvn -B -q -pl eval -am test -Dtest='FinderFactoryTest,EvalCliRunTest' -Dsurefire.failIfNoSpecifiedTests=false`
  Expected: a compilation failure (the methods don't exist yet).

- [ ] **Step 3: Implement.**
  - `baseConfig` = `PipelineFactory.config(configOverrides(env))`.
  - In Tune, TrainJudge and LlmJudge, replace `PipelineConfig.defaults()` with
    `FinderFactory.baseConfig(System::getenv)`. LlmJudge applies its own `--overrides` / `--overrides-file` on top of
    that base.
  - Run gets `@Option(names = "--label")`. The finder name passed to `Scorer.score` becomes `reportName(finder, label)`,
    so the report files and title carry it.
  - Run calls `f.find(doc, new FinderOptions(true, null))` in mode A, and the same through `ModeBRunner.find`. Mentions
    are unchanged; rejected candidates come back as `FinderResult.rejected()`.

- [ ] **Step 4: Run the tests again; expect PASS.** Then `mvn -B -q -pl eval -am verify` is green.

- [ ] **Step 5: Commit.**
  `feat(eval): tune, train-judge and llm-judge read FINDER_CONFIG; run --label`

### Task 0.2: Per-document counts, absorbed misses, paired bootstrap, `compare`

**Files:**
- Modify: `EV/score/EvalReport.java`:
  - add `Map<String, Metrics> namesByDocument` and `int absorbed`, as the last two components;
  - update `withSamples` and `withNotes`.
- Modify: `EV/score/Scorer.java` (fill both fields), `EV/score/ReportWriter.java` (one markdown line).
- Create: `EV/score/PairedBootstrap.java`.
- Modify: `EV/EvalCli.java` (new `Compare` subcommand, registered in `subcommands`).
- Test: `ET/score/ScorerTest.java`, `ET/score/PairedBootstrapTest.java`.
- Docs: `CLAUDE.md`, Evaluation section: one bullet for `compare`, `run --label` and the absorbed line.

**Interfaces:**
- Produces: `EvalReport.namesByDocument()`, keyed by docId over every scored document. A document without a result gets
  all its gold as `fn`.
- Produces: `EvalReport.absorbed()`, span scoring only, 0 at document level.
- Produces: `PairedBootstrap.Difference(int documents, double baseF1, double newF1, double observed, double low, double high)`.
- Produces: `static Difference PairedBootstrap.f1(Map<String, Metrics> base, Map<String, Metrics> candidate, int iterations, long seed)`.

- [ ] **Step 1: Write the failing tests.**

```java
// ScorerTest
@Test void namesByDocumentSumsToNames() { /* two docs, one hit and one miss each */
  EvalReport r = Scorer.score(docs, results, opts);
  assertThat(r.namesByDocument()).containsOnlyKeys("d1", "d2");
  assertThat(r.namesByDocument().values().stream().reduce(Metrics.ZERO, Metrics::plus)).isEqualTo(r.names());
}
@Test void absorbedCountsGoldInsideALongerRejectedMention() {
  // gold "Silene" [0,6); no accepted mention there; rejected mention "Silene taxa" [0,11) in the same block
  assertThat(Scorer.score(docs, results, opts).absorbed()).isEqualTo(1);
}
// PairedBootstrapTest
@Test void identicalRunsDifferByZero() {
  var d = PairedBootstrap.f1(m, m, 2000, 1);
  assertThat(d.observed()).isZero(); assertThat(d.low()).isZero(); assertThat(d.high()).isZero();
}
@Test void betterOnEveryDocumentIsSignificant() {  // 50 docs, candidate turns one fn into a tp per doc
  assertThat(PairedBootstrap.f1(base, better, 2000, 1).low()).isPositive();
}
@Test void sameSeedSameInterval() {
  assertThat(PairedBootstrap.f1(base, other, 2000, 7)).isEqualTo(PairedBootstrap.f1(base, other, 2000, 7));
}
@Test void noCommonDocumentsIsAnError() {
  assertThatThrownBy(() -> PairedBootstrap.f1(Map.of("a", m1), Map.of("b", m1), 100, 1))
      .isInstanceOf(IllegalArgumentException.class);
}
```

- [ ] **Step 2: Run them and see them fail.**
  `mvn -B -q -pl eval -am test -Dtest='ScorerTest,PairedBootstrapTest' -Dsurefire.failIfNoSpecifiedTests=false`

- [ ] **Step 3: Implement.**
  - **Scorer:** after each document, put the change in the `names` accumulator into `namesByDocument`.
  - **absorbed:** in `scoreSpans`, count each unmatched gold name lying inside a `FinderResult.rejected()` mention of the
    same block that is strictly longer (`m.start() <= g.start() && g.end() <= m.end()` and longer).
  - **PairedBootstrap:**
    - documents = intersection of the key sets, sorted;
    - resample them with replacement, `iterations` times, using `new SplittableRandom(seed)`;
    - micro F1 of each side from summed `Metrics`;
    - `low` and `high` are the 2.5th and 97.5th percentiles of `newF1 - baseF1`;
    - `observed` comes from the full set.
  - **ReportWriter:** below the table, unless document level, add
    `Gold names inside a longer rejected candidate (absorbed): N`.
  - **`compare --base <json> --new <json> [--iterations 10000] [--seed 42]`:**
    - reads both reports with `FinderJson.mapper()`;
    - a report with an empty `namesByDocument` fails with "re-run this report: it predates per-document counts";
    - if the document sets differ, prints a WARN with both counts and uses the intersection;
    - prints both names P/R/F1, the observed difference and its 95% interval;
    - prints a verdict: `worse` if `high < 0`, `better` if `low > 0`, else `no significant difference`.

- [ ] **Step 4: Run the tests again; expect PASS.** `mvn -B -q -pl eval -am verify` is green.

- [ ] **Step 5: Commit.**
  `feat(eval): per-document counts, absorbed misses and a paired bootstrap compare command`

### Task 0.3: `gap`: gold names whose genus COL does not know

**Files:**
- Create: `EV/score/DictionaryGap.java`.
- Modify: `EV/EvalCli.java` (new `Gap` subcommand).
- Test: `ET/score/DictionaryGapTest.java`.
- Docs: `CLAUDE.md`, Evaluation section, one bullet.

**Interfaces:**
- Produces: `DictionaryGap.Result(int names, int abbreviated, int known, int unknown, int unknownFound, List<String> unknownExamples)`.
- Produces: `static Result DictionaryGap.measure(List<GoldDocument> docs, ColDictionary dict, @Nullable Map<String, FinderResult> found, ScoreOptions opts)`.

- [ ] **Step 1: Write the failing test.**
  Build the dictionary from an inline NameUsage TSV with the header of
  `finder-core/src/test/resources/dict/NameUsage-sample.tsv`, holding Carabus, "Carabus nigrus" and Carabidae. The gold
  has "Carabus nigrus", "Durabilispora carpatica", "CARABIDAE", "C. nigrus", and a REFERENCE-block name excluded by
  `opts`. `found` has an exact-span mention for "Durabilispora carpatica".

```java
var r = DictionaryGap.measure(docs, dict, found, opts);
assertThat(r.names()).isEqualTo(4);
assertThat(r.abbreviated()).isEqualTo(1);
assertThat(r.known()).isEqualTo(2);           // Carabus nigrus; CARABIDAE read as Carabidae
assertThat(r.unknown()).isEqualTo(1);
assertThat(r.unknownFound()).isEqualTo(1);
assertThat(r.unknownExamples()).containsExactly("Durabilispora");
```

- [ ] **Step 2: Run it and see it fail.** `mvn -B -q -pl eval -am test -Dtest=DictionaryGapTest -Dsurefire.failIfNoSpecifiedTests=false`

- [ ] **Step 3: Implement.**
  - **measure:**
    - only gold names outside `opts.excludedBlocks()`;
    - abbreviated means `Scorer.goldKind == ABBREVIATED`, counted and skipped;
    - the first word is the gold text up to the first whitespace, without leading `(`;
    - an all-caps word is cased as first letter upper, rest lower;
    - known = `dict.isGenus(w) || dict.isUninomial(w)`;
    - `unknownFound` counts unknown gold names for which `found` has a mention with the same block, start and end;
    - examples are the first 50 distinct unknown words in document order.
  - **Command:** `gap --corpus <dir> --split dev|test [--finder <name>] [--dictionary <file>]`.
    - It runs the finder in mode A only when `--finder` is given.
    - It prints the six numbers, the known share among non-abbreviated names, and the examples.
    - The excluded blocks follow the same pensoft/curated rule as `run`.

- [ ] **Step 4: Run the test again; expect PASS.**

- [ ] **Step 5: Commit.** `feat(eval): gap command, gold names whose genus the COL dictionary lacks`

### Task 0.4: Measure the baseline, the ablation, the ceiling and the gap (no production code)

**Files:**
- Create: `eval/configs/nognf.json`, `eval/configs/ceiling.json`, `eval/configs/ceiling-nognf.json`.
- Create: `docs/archive/replace-gnfinder-results.md`.
- Create: new reports in `eval/reports/`.

- [ ] **Step 1: Start the services and build.**
  - `mvn -B -q -DskipTests install`.
  - `nohup gnfinder -p 8778 > data/run/gnfinder.log 2>&1 &`. Check that
    `curl -s localhost:8778/api/v1/version` prints v1.5.0.
  - Set `export FINDER_DICTIONARY=$PWD/eval/work/dictionary-316691.bin`.
  - Check that one mode B document converts with `--cache-only` without GROBID (the TEI is cached). If it doesn't,
    start GROBID (`docker compose --profile grobid up -d grobid`).

- [ ] **Step 2: Baseline reports (label `base`).** For split in dev and test, run:

```
ev() { mvn -q -pl eval exec:java -Dexec.args="$*"; }
ev run --finder pipeline --label base --corpus eval/corpus/curated --split $S --mode A
ev run --finder pipeline --label base --corpus eval/corpus/pensoft --split $S --mode A
ev run --finder pipeline --label base --corpus eval/corpus/pensoft --split $S --mode B --cache-only
```

  Expected: test names F1 within .005 of .881 / .951 / .793, the 2026-11-29 reports. A larger drift means stop and
  find out why.

- [ ] **Step 3: Ablation.**
  1. Write `eval/configs/nognf.json`:
     `{"enabledGenerators":["OTU","DICTIONARY","SUFFIX","ITALIC","TAXON_MARKUP"]}`.
  2. Run `FINDER_CONFIG=eval/configs/nognf.json ev train-judge --corpus eval/corpus/curated --corpus eval/corpus/pensoft
     --mode-b`.
  3. Merge the printed overrides into `nognf.json`.
  4. Run the six reports of Step 2 with `--label nognf` and that `FINDER_CONFIG`.
  5. Run `ev compare --base <base json> --new <nognf json>` for each of the six pairs.

- [ ] **Step 4: Recall ceilings.**
  - `ceiling.json` = `{"judgeBias":50}`.
  - `ceiling-nognf.json` = `nognf.json` plus `"judgeBias":50`.
  - Run the three dev reports with each, labels `ceiling` and `ceiling-nognf`. Recall here is what the candidates can
    reach at best.

- [ ] **Step 5: Gap.** `gap --corpus eval/corpus/curated --split dev --finder gnfinder`, then the same for
  `eval/corpus/pensoft`.

- [ ] **Step 6: Write `docs/archive/replace-gnfinder-results.md`, section "Phase 0".** It holds:
  - a table per target: base and nognf P/R/F1, the difference with its interval and verdict, the ceiling recall, and
    `absorbed`;
  - the gap numbers;
  - two sentences on what gnfinder's marginal value is and where it lies, by kind and block.

- [ ] **Step 7: Commit.** The reports, `eval/configs/*.json` and the results note:
  `docs: phase 0 baseline, gnfinder ablation, recall ceiling and COL gap`

---

## Phase 1: the grammar and the SHAPE generator

### Task 1.1: Qualifiers, infrageneric ranks and hybrids in `NameShape.follow`

**Files:**
- Modify: `FC/pipeline/NameShape.java`.
- Test: create `FT/pipeline/NameShapeTest.java`; extend `FT/pipeline/PipelineNameFinderTest.java`.

**Interfaces:**
- Produces: `record NameShape.Run(int lastToken, int endCp, boolean subgenus, int epithets, int firstEpithetToken, boolean infrageneric, boolean qualifier, boolean hybrid)`.
  It keeps a 5-argument constructor that sets the three new flags to false; `DictionaryGenerator:88` uses it.
- Produces: `NameShape.QUALIFIERS = Set.of("cf", "aff", "nr", "gr")`.
- Produces: `NameShape.INFRAGENERIC_MARKERS = Set.of("sect", "subsect", "ser", "subser", "section", "sectio", "series", "subg", "subgen", "subgenus")`.
- Changes: `RANK_MARKERS` gains `nothosubsp` and `nothovar`.

- [ ] **Step 1: Write the failing tests** in `NameShapeTest`.
  The rules accept any lower-case word outside `STOP` as an epithet, and any COL-free word as a bare infraspecific one.
  A helper `span(text)` follows from the first token and returns `text[0, run.endCp())`.

```java
assertThat(span("Trimeresurus cf. stejnegeri Schmidt")).isEqualTo("Trimeresurus cf. stejnegeri");
assertThat(span("Solenopsis gr. pygmaea Forel")).isEqualTo("Solenopsis gr. pygmaea");
assertThat(span("Carabus cf. 1987")).isEqualTo("Carabus");
assertThat(span("Lepiota sect. Lepiota species")).isEqualTo("Lepiota sect. Lepiota");
assertThat(span("Scutellaria Ser. Javanicae C. Y. Wu")).isEqualTo("Scutellaria Ser. Javanicae");
assertThat(span("Conocybe section Pilosellae (Bolbitiaceae)")).isEqualTo("Conocybe section Pilosellae");
assertThat(span("Entoloma subg. Cubospora based")).isEqualTo("Entoloma subg. Cubospora");
assertThat(span("Salix × fragilis L.")).isEqualTo("Salix × fragilis");
assertThat(span("Salix ×fragilis")).isEqualTo("Salix ×fragilis");
assertThat(span("Salix x fragilis")).isEqualTo("Salix x fragilis");
assertThat(span("Mentha aquatica × M. spicata")).isEqualTo("Mentha aquatica");
assertThat(span("Rosa canina nothovar. glandulosa")).isEqualTo("Rosa canina nothovar. glandulosa");
assertThat(span("Carabus (Megodontus) violaceus")).isEqualTo("Carabus (Megodontus) violaceus");   // unchanged
```

  Also assert the flags: `infrageneric` for the four sect/ser/section/subg cases, `qualifier` for cf/gr, `hybrid` for
  the three Salix forms.

  In `PipelineNameFinderTest`, with GNFINDER off and the text wholly italic, each of "Lepiota sect. Lepiota",
  "Trimeresurus cf. stejnegeri" and "Salix × fragilis" gives exactly one mention with that verbatim:
  - the first of kind INFRAGENERIC;
  - the second named "Trimeresurus stejnegeri", with qualifier "cf.";
  - the third keeping the sign in its name.

- [ ] **Step 2: Run them and see them fail.**
  `mvn -B -q -pl finder-core -am test -Dtest='NameShapeTest,PipelineNameFinderTest' -Dsurefire.failIfNoSpecifiedTests=false`

- [ ] **Step 3: Implement in `NameShape.follow`.** All three new rules apply only before the first epithet (count 0).
  - **Interposed qualifier.** A token in `QUALIFIERS`, an optional `.` in the gap, then an epithet passing
    `rules.epithet()`: the run takes both. A qualifier with no such epithet ends the run before the qualifier.
  - **Infrageneric marker.** Applies right after the genus with no subgenus. A token whose lower case without a trailing
    dot is in `INFRAGENERIC_MARKERS`, an optional `.`, whitespace, then a capitalised, non-abbreviated word of 3 or more
    letters. The run ends at that word with `infrageneric = true`, and no epithet follows.
  - **Hybrid.** The gap before the specific epithet may be whitespace + `×` (U+00D7) + optional whitespace, or the
    lower-case token `x` between whitespace. That holds only if an epithet follows and passes `rules.epithet()`; then
    `hybrid = true`. A `×` before a capitalised word never joins.
  - If name-parser rejects one of the pipeline cases, fix the name handed to the parser in `ParserStage` (for example
    parse without the qualifier). Do not drop the span.

- [ ] **Step 4: Run all finder-core tests.** `mvn -B -q -pl finder-core -am verify`.
  Existing tests in `DictionaryGeneratorTest`, `MarkupGeneratorTest` and `PipelineNameFinderTest` that now see the new
  coverage get their expectation updated, with a one-line comment saying why. Every other failure is a bug.

- [ ] **Step 5: Commit.**
  `feat(finder): the name grammar takes interposed qualifiers, infrageneric ranks and named hybrids`

### Task 1.2: `Generator.SHAPE` and the `ShapeGenerator`

**Files:**
- Modify:
  - `finder-api/src/main/java/org/catalogueoflife/garrulus/finder/api/Generator.java`: `OTU, GNFINDER, SHAPE, DICTIONARY, SUFFIX, ITALIC, TAXON_MARKUP`
  - `finder-api/src/main/resources/finder-api.yaml:210`: the same enum
  - `FC/pipeline/ThresholdJudge.java`: `SHAPE` in `NAME_GENERATOR_SET`
  - `FC/pipeline/AllCapsNames.java:55`: `SHAPE` in `WORD_GENERATORS`
- Create: `FC/pipeline/LatinShape.java`, `FC/pipeline/ShapeGenerator.java`.
- Test: `FT/pipeline/LatinShapeTest.java`, `FT/pipeline/ShapeGeneratorTest.java`. Both use the `NameUsage-sample.tsv`
  fixture, as `DictionaryGeneratorTest` does: Carabus, "Carabus nigrus", Major, Rosa, Carabidae.

**Interfaces:**
- Produces: `static boolean LatinShape.epithetLike(String w)`.
  - True for lower-case letters with optional inner hyphens, at least 4 letters, ending in one of
    `ensis, ense, oides, orum, arum, ii, ae, us, um, is, a, e, i`.
  - False for a word in `LatinShape.SCIENCE_WORDS`:
    `taxa, data, fungi, larvae, larva, algae, bacteria, media, criteria, phenomena, formula, formulae, area, areas, nova, lato, stricto, incertae, sedis, vitae, via, versus, ca, circa, alia`.
- Produces: `new ShapeGenerator(ColDictionary dict, CommonWords common)`, a `CandidateGenerator` with id `SHAPE`.
  Its candidate features, all Boolean:
  - `shapeKnownGenus`: the first word, or the base of an abbreviation, is a COL genus or uninomial;
  - `shapeLatinEpithet`: some epithet of the run is not a COL epithet;
  - `shapeStrong`: the run has at least one epithet, every epithet is a COL epithet or `epithetLike`, and the first word
    is an abbreviation or `shapeKnownGenus`.

- [ ] **Step 1: Write the failing tests.**

```java
// LatinShapeTest
assertThat(LatinShape.epithetLike("yuelingensis")).isTrue();
assertThat(LatinShape.epithetLike("carpatica")).isTrue();
assertThat(LatinShape.epithetLike("taxa")).isFalse();
assertThat(LatinShape.epithetLike("was")).isFalse();
assertThat(LatinShape.epithetLike("Carabus")).isFalse();
// ShapeGeneratorTest (verbatims of the candidates, in order)
assertThat(run("Carabus yuelingensis sp. nov. is described")).containsExactly("Carabus yuelingensis");
assertThat(run("Carabus taxa are diverse")).containsExactly("Carabus");
assertThat(run("Carabus was found")).containsExactly("Carabus");
assertThat(run("The beetle Durabilispora carpatica was found")).containsExactly("Durabilispora carpatica");
assertThat(run("However, DNA and PCR of CARABIDAE")).containsExactly("CARABIDAE");   // name "Carabidae"
assertThat(run("Major minor and Major")).containsExactly("Major minor", "Major");
assertThat(run("V. yuelingensis differs")).containsExactly("V. yuelingensis");
assertThat(runEs("Aniba es un género")).containsExactly("Aniba");
assertThat(run("Salix × fragilis and Mentha aquatica × M. spicata"))
    .containsExactly("Salix × fragilis", "Mentha aquatica", "M. spicata");
assertThat(runInBlock(BlockType.REFERENCE, "Carabus nigrus Smith")).isEmpty();
// features
assertThat(features("Carabus yuelingensis sp. nov.")).containsEntry("shapeStrong", true).containsEntry("shapeLatinEpithet", true);
assertThat(features("Durabilispora carpatica")).containsEntry("shapeStrong", false).containsEntry("shapeKnownGenus", false);
```

- [ ] **Step 2: Run them and see them fail.**
  `mvn -B -q -pl finder-core -am test -Dtest='LatinShapeTest,ShapeGeneratorTest' -Dsurefire.failIfNoSpecifiedTests=false`

- [ ] **Step 3: Implement `ShapeGenerator.generate`.** It runs over every block except REFERENCE, on `Tokenizer`
  tokens, with the act markers and the subgenus rule as `DictionaryGenerator.scan` builds them. Three kinds of start:
  - **A capitalised, non-abbreviated, not all-caps token of 2 or more letters.**
    - It is skipped when `common` contains its lower case and the dictionary knows it neither as a genus nor as a
      uninomial. This drops "The" and "However" and keeps "Major".
    - It then follows `NameShape.follow` with these rules:
      - epithet = `dict.isEpithet(w) || (LatinShape.epithetLike(w) && !common.contains(w))`;
      - bare infraspecific = the dictionary generator's rule: a COL epithet and, outside italics, no common English
        word;
      - subgenus and markers as in `DictionaryGenerator`.
  - **An abbreviation "X." or "Xy." followed by an epithet under the same rule.** Without one, there is no candidate.
  - **An all-caps token of 3 or more letters.** Its cased form (first letter upper, rest lower) must be a COL genus or
    uninomial, or carry a suprageneric `SuffixRules` rank. That gives one single-word candidate named by the cased form.

  Each start emits one candidate, the longest run, and scanning continues after `run.lastToken()`. The name is
  `NameShape.collapse(verbatim)`, except for the all-caps case.
  All-caps pairs ("PEGANUM HARMALA") stay with the dictionary branch of `AllCapsNames.join`, and all-caps new names
  with `AllCapsNames.copy`; SHAPE adds nothing there.

- [ ] **Step 4: Run the tests again; expect PASS.** `mvn -B -q -pl finder-api,finder-core -am verify` is green.

- [ ] **Step 5: Commit.** `feat(finder): SHAPE generator, name-shaped spans that need no COL word`

### Task 1.3: Wire SHAPE into the pipeline and the judge

**Files:**
- Modify:
  - `FC/pipeline/PipelineNameFinder.java`: constructor ~189, `fullSupport` ~648, `namesInDoc` ~365, class Javadoc
  - `FC/pipeline/CandidateFeatures.java`: add `boolean shapeStrong, boolean shapeLatinEpithet` last; the old 13- and
    14-argument constructors set them to false
  - `FC/pipeline/FeatureExtractor.java`
  - `FC/pipeline/ThresholdJudge.java`: `FEATURES`, `vector`, Javadoc
- Test: `FT/pipeline/PipelineNameFinderTest.java`, `FT/pipeline/ThresholdJudgeTest.java`,
  `FT/pipeline/FeatureExtractorTest.java`.

**Interfaces:**
- Consumes: the `ShapeGenerator` feature keys of Task 1.2.
- Produces: judge features `shapeStrong` and `shapeLatinEpithet`, both 0 or 1. They are 1 only when SHAPE proposed
  exactly the span and its candidate carries the flag.
- Produces: `fullSupport(p, f) = exact GNFINDER || f.italic() || f.shapeStrong()`; `newNames` takes as eligible the
  multi-word candidates with full support **or SHAPE on exactly the span** (spec: SHAPE plus a new-name act is certain,
  also for a new genus that COL cannot know).

- [ ] **Step 1: Write the failing tests.** Pipeline tests run with a config whose `enabledGenerators` are
  `OTU, SHAPE, DICTIONARY, SUFFIX, ITALIC, TAXON_MARKUP` and a null gnfinder client.

```java
// plain text, no italics
assertThat(certainNames("Carabus yuelingensis sp. nov. (Coleoptera: Carabidae) is new."))
    .contains("Carabus yuelingensis");                 // new name with full support via shapeStrong; act SP_NOV attached
assertThat(certainNames("We found Carabus nigrus here.")).contains("Carabus nigrus");   // SHAPE + DICTIONARY, BINOMIAL
assertThat(certainNames("We found Durabilispora carpatica here.")).doesNotContain("Durabilispora carpatica"); // judged
assertThat(certainNames("Durabilispora carpatica gen. et sp. nov. is new.")).contains("Durabilispora carpatica");
// density ignores SHAPE-only candidates
assertThat(densityOf(textWithTenUnknownCapitalisedWords, shapeOn)).isEqualTo(densityOf(sameText, shapeOff));
// ThresholdJudgeTest
assertThat(ThresholdJudge.FEATURES).contains("shapeStrong", "shapeLatinEpithet");
assertThat(ThresholdJudge.vector(featuresWithShapeStrong)).containsEntry("shapeStrong", 1.0);
```

- [ ] **Step 2: Run them and see them fail.**
  `mvn -B -q -pl finder-core -am test -Dtest='PipelineNameFinderTest,ThresholdJudgeTest,FeatureExtractorTest' -Dsurefire.failIfNoSpecifiedTests=false`

- [ ] **Step 3: Implement.**
  - **Constructor:** with SHAPE enabled, add `new Gen(new ShapeGenerator(dict, common), EnumSet.of(Generator.SHAPE))`
    before DICTIONARY.
  - **namesInDoc:** the parsed candidates whose generators are not exactly `{SHAPE}`.
  - **FeatureExtractor:** read the two flags from the merged features only when `exactGenerators()` contains SHAPE.
  - **Certainty:** `isCertain`, `strongGn`, `gnfinderNov` and `certainConfidence` are otherwise unchanged.
  - **Javadoc:** update the "Who is judged" paragraph.

- [ ] **Step 4: Run `mvn -B -q verify` for all modules.** Expected: green. The GNFINDER path is untouched, and
  `GnfinderClientIT` still runs.

- [ ] **Step 5: Commit.** `feat(finder): SHAPE candidates in the pipeline, shapeStrong gives full support`

### Task 1.4: Train and measure Phase 1

**Files:**
- Create: `eval/configs/shape-p1.json`.
- Modify: `docs/archive/replace-gnfinder-results.md` (section "Phase 1").
- Create: new reports.

- [ ] **Step 1: Train.**
  1. Write `eval/configs/shape-p1.json`:
     `{"enabledGenerators":["OTU","SHAPE","DICTIONARY","SUFFIX","ITALIC","TAXON_MARKUP"]}`.
  2. Run `FINDER_CONFIG=eval/configs/shape-p1.json ev train-judge --corpus eval/corpus/curated --corpus eval/corpus/pensoft
     --mode-b`.
  3. Merge the overrides into the file.
  4. Note the trained weights of `shapeStrong`, `shapeLatinEpithet` and `dictHit.NONE`.

- [ ] **Step 2: Report.** Run the six reports of Task 0.4 Step 2 with `--label shape-p1`. Then `compare` each against
  `base` and against `nognf`. Time each mode A run with `time` and record documents per second next to base.

- [ ] **Step 3: Write "Phase 1" into the results note.**
  - Per target: P/R/F1, both differences with intervals, `absorbed`, and the `candidates` and `certain` diagnostics
    against base.
  - The kinds and blocks that moved most.
  - The top 20 false positives and false negatives that SHAPE introduced, from the markdown reports.

- [ ] **Step 4: Commit.** `docs: phase 1 results, SHAPE against gnfinder and the ablation`

- [ ] **Step 5: Gate.**
  - **Continue to Phase 2:** shape-p1 has a higher mean dev F1 than nognf.
  - **Stop and report to Markus:** shape-p1 is significantly worse than nognf on any dev target.
  - **A fallback for absorbed spans goes into the Phase 2 plan** if `absorbed` is at least 1% of the gold names of a
    target. That means a rejected head falls back to its supported inner genus, which touches the merger, `finish`,
    `JudgeTuner` and `JudgeTrainer`.

## Deliberate differences from the spec in this plan

- `Generator.GNFINDER` and `Evidence.gnfinderOddsLog10` stay until Phase 5, and so do `EpithetGuard`, the gnfinder
  branch of `AllCapsNames`, `gnfinderNov` and `strongGn`. The baseline config has to keep running so it can be compared.
- `AbbreviationExpander`'s lone-genus source rule moves to Phase 2. Without a word score, SHAPE cannot vouch for a lone
  genus.
- There is no separate `NameGrammar` class. `NameShape.follow` already is the walker that the dictionary, italic and
  SHAPE generators share.
- Hybrids need no tokenizer change. The `×` is read from the gap between tokens.

## After this plan

Write `docs/archive/plans/<date>-replace-gnfinder-phase2-5.md` from the measured numbers. It covers:
- the word model (`LatinWordModel`, `build-word-model`, `genusLatin` and `epithetLatin`, a certain cutoff replacing the
  role of `certainOdds` for SHAPE, and the abbreviation source rule);
- context and document evidence;
- the Pensoft train split and abstract-only variants;
- the replacement gate;
- the removal of gnfinder;
- ADR-0011.

The Phase 0 gap and ceiling numbers decide whether the dictionary needs more sources. The Phase 1 `absorbed` numbers
decide the fallback.
