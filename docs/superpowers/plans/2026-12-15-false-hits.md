# False hits: rules, judge evidence and the genus guard — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The finder stops accepting the wrong names of `docs/false-hits.md`, and a genus nothing in a work supports is never a main subject.

**Architecture:** Grammar and expander rules act before the judge; seven new judge features are trained on a regression corpus built from production's false hits; a guard beside `Salience` withholds main-subject status after matching. Everything ships as one finder rollout.

**Tech Stack:** Java 25, Maven, JUnit 5 with AssertJ, picocli (eval CLI), native gnfinder v1.5.0, Postgres (two read-only queries on production).

**Spec:** `docs/superpowers/specs/2026-12-15-false-hits-design.md`. Read it first, with `docs/false-hits.md`, `docs/judging.md` and `docs/eval.md`.

## Global Constraints

- One rollout: nothing is deployed before Task 13 is done. Never push, never start Jenkins; Markus does both.
- Commit on `main`, no branch; stage only the files of the task. No Claude attribution in commit messages.
- Train on dev splits only. Never read, print or tune against documents of a test split. The live test split is scored exactly once, in Task 13.
- No judge weight is set by hand. Word lists grow from the cases, the census and dev documents only.
- Every word list feeds a trained feature or a rule that COL overrules (`ColDictionary.isBinomial`). No stop list.
- A name COL cannot know yet must survive every rule (new species, new genera).
- Eval dictionary: `eval/work/dictionary-317037.bin` (`FINDER_DICTIONARY`). All comparisons use baselines run on it.
- Reports: STRICT reports go to `eval/reports` and are committed; OVERLAP reports are not.
- Sandbox: `~/.m2` is read-only, so `mvn install` and `exec:java` fail. Build with
  `mvn -o -B -q -DskipTests -pl eval -am package` and run the CLI from the jars
  (`java -Djava.io.tmpdir=$TMPDIR --enable-native-access=ALL-UNNAMED -cp <eval, finder-core, finder-api target jars>:<mvn -o -pl eval dependency:build-classpath, without garrulus-*> org.catalogueoflife.garrulus.eval.EvalCli …`).
  Unit tests: `mvn -o -B -pl <module> -am test -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false`. The Rust name
  parser unpacks a library into `java.io.tmpdir`; if a test fails on that, pass a writable one to the forked JVM.
  gnfinder is started as `HOME=<scratch dir> ~/go/bin/gnfinder -p 8778`. ITs need Docker; if the sandbox blocks a
  command (Docker, a host), say which and hand the exact command to Markus.
- `README.md` "Configuration" follows every new `application.yml` property (`ConfigurationDocTest`); `finder-api.yaml`
  follows every new hint.

## Review Focus

1. **A document that is not English.** The species-epithet rule uses the common words of the document's language: a
   German abstract cuts "Carabus viele", an English one does not. Test in Task 4.
2. **Text all in capitals.** `capsInMixedCase` must stay silent for "CARABUS" in an all-caps title or heading. Test in Task 7.
3. **A new species printed without italics, mentioned twice.** "Xus alba sp. nov." and, later, a plain "Xus alba": both
   stay binomials although "alba" is a common word and COL lacks the pair. Test in Task 4.
4. **An abbreviation whose only source follows it, and the judge rejects that source.** The expansion is undone and the
   mention id of `expandedFrom` is absent, with no exception from the forward reference. Test in Task 6.
5. **A genus whose species are printed with a subgenus or abbreviated.** "Carabus (Morphocarabus) monilis" and an
   expanded "C. monilis" both support the lone *Carabus* for the guard. Test in Task 11.

---

### Task 1: `eval explain`

**Files:**
- Create: `eval/src/main/java/org/catalogueoflife/garrulus/eval/tune/Explain.java`
- Modify: `eval/src/main/java/org/catalogueoflife/garrulus/eval/EvalCli.java` (new subcommand `explain`, registered beside `gold-suspects`)
- Modify: `eval/src/main/java/org/catalogueoflife/garrulus/eval/corpus/LiveDocuments.java`
- Test: `eval/src/test/java/org/catalogueoflife/garrulus/eval/tune/ExplainTest.java`, `eval/src/test/java/org/catalogueoflife/garrulus/eval/corpus/LiveDocumentsTest.java`

**Interfaces:**
- Produces: `LiveDocuments.fullOrAbstract(JsonNode work, @Nullable String jats) : @Nullable Document`: the typed blocks of
  the API's `text` array (id, type, level, text; no styles) when it is a non-empty array, else `document(work, jats)`.
- Produces: `Explain.Line(String blockId, BlockType blockType, String verbatim, String name, NameKind kind, boolean certain, double score, boolean accepted, @Nullable Double odds, Map<String, Double> contributions)`;
  `Explain.lines(PipelineNameFinder finder, Document doc, @Nullable Pattern match) : List<Line>`;
  `Explain.format(Line line, String context) : String`.
  `contributions` holds every feature of `ThresholdJudge.vector` with a non-zero value, mapped to value × weight, in
  vector order; `accepted` is `certain || score >= threshold`; `match` is tested with `find()` on verbatim and name.
- CLI: `explain (--work <id>... [--api <base>] | --corpus <dir> --doc <docId>) [--match <regex>] [--dictionary <file>]`,
  config from `FINDER_CONFIG` as `run` does. A work comes from `GarrulusClient`; output is one block per candidate:
  type, verbatim, name, kind, CERTAIN / judged:ACCEPT / judged:reject, score, odds, 45 code points of context either
  side, then the contributions.

- [ ] **Step 1: Write the failing tests**

```java
// LiveDocumentsTest
@Test void fullTextBlocksWhenTheApiReturnsThem() {
  JsonNode w = json("{\"id\":7,\"language\":\"en\",\"title\":\"T\",\"abstract\":\"A long abstract.\",\"text\":["
      + "{\"id\":\"b1\",\"type\":\"TITLE\",\"level\":0,\"text\":\"T\"},{\"id\":\"b9\",\"type\":\"REFERENCE\",\"level\":0,\"text\":\"Sousa A. 2001.\"}]}");
  Document d = LiveDocuments.fullOrAbstract(w, null);
  assertThat(d.id()).isEqualTo("garrulus:7");
  assertThat(d.blocks()).extracting(Block::id).containsExactly("b1", "b9");
  assertThat(d.blocks().get(1).type()).isEqualTo(BlockType.REFERENCE);
}
@Test void titleAndAbstractWithoutText() {
  JsonNode w = json("{\"id\":7,\"language\":\"en\",\"title\":\"T\",\"abstract\":\"A long abstract.\",\"text\":null}");
  assertThat(LiveDocuments.fullOrAbstract(w, null).blocks()).extracting(Block::type)
      .containsExactly(BlockType.TITLE, BlockType.ABSTRACT);
}
// ExplainTest: dictionary from a NameUsage TSV with genus Scopus and species Scopus umbretta (as GoldSuspectsTest
// builds its finder), config {"enabledGenerators":["DICTIONARY","ITALIC"]}
@Test void judgedUninomialWithItsContributions() {
  Document d = doc("We searched Scopus for records.");
  List<Explain.Line> lines = Explain.lines(finder, d, Pattern.compile("Scopus"));
  assertThat(lines).hasSize(1);
  Explain.Line l = lines.get(0);
  assertThat(l.verbatim()).isEqualTo("Scopus");
  assertThat(l.kind()).isEqualTo(NameKind.UNINOMIAL);
  assertThat(l.certain()).isFalse();
  double w = finder.config().judgeWeights().get("dictHit.GENUS");
  assertThat(l.contributions()).containsEntry("dictHit.GENUS", w);
  assertThat(l.contributions()).doesNotContainKey("italic");
  assertThat(l.accepted()).isEqualTo(l.score() >= finder.config().judgeThreshold());
}
@Test void matchFiltersCandidates() {
  assertThat(Explain.lines(finder, doc("Scopus umbretta nests."), Pattern.compile("Carabus"))).isEmpty();
}
```

- [ ] **Step 2: Run them, expect compile failures** (`-pl eval -am test -Dtest='ExplainTest,LiveDocumentsTest'`).
- [ ] **Step 3: Implement** `fullOrAbstract`, `Explain` (on `PipelineNameFinder.prepare`, `Prepared.candidates()`, a `ThresholdJudge` of the finder's config) and the subcommand.
- [ ] **Step 4: Run the tests, expect PASS.** Then, with gnfinder running, `explain --work 2522165 --match '(?i)osca'` must print the title's `OSCA` as `judged:ACCEPT` with a `groupWordFollows` contribution (the spec's table).
- [ ] **Step 5: Add `explain` to `docs/eval.md`** ("Runs" list, with the sandbox way of running the CLI from the constraints above) **and commit** (`feat(eval): explain, a candidate's features and judge score for one work`).

---

### Task 2: The falsehits corpus and the census

**Files:**
- Create: `eval/corpus/falsehits/works.tsv`, `eval/corpus/falsehits/README.md`, `eval/scripts/homonym-census.sql`
- Create: `eval/src/main/java/org/catalogueoflife/garrulus/eval/curated/FalseHitsSelector.java`
- Modify: `EvalCli.java` (subcommand `falsehits-select`)
- Test: `eval/src/test/java/org/catalogueoflife/garrulus/eval/curated/FalseHitsSelectorTest.java`

**Interfaces:**
- `works.tsv` columns (tab, header row): `workId`, `word`, `role` (`CASE` or `COUNTER`), `split` (`dev` or `test`), `note`.
  `word` is the wrong name's first word as the index stores it ("Osca" for OSCA).
- Produces: `FalseHitsSelector.Row(long workId, String word, Role role, String split, String note)`, `enum Role { CASE, COUNTER }`,
  `FalseHitsSelector.read(Path worksTsv) : List<Row>`;
  `FalseHitsSelector.excerpt(JsonNode work, String word, int maxReferences) : @Nullable Document`;
  `FalseHitsSelector.draft(List<Mention> accepted, Row row) : List<Mention>`.
- `excerpt`: without a `text` array, `LiveDocuments.document(work, null)`. With one: every TITLE and ABSTRACT block; every
  other non-REFERENCE block whose text holds `word` as a whole word, any case; REFERENCE blocks up to `maxReferences`,
  those holding the word first, then the earliest; all in the work's order with the API's block ids. docId
  `garrulus:<id>`. Only for licence `cc-by` or `cc0`, else title and abstract.
- `draft`: for a CASE row, the mentions without those whose name's first word equals `word` ignoring case; for a COUNTER
  row, all of them.
- CLI: `falsehits-select --works eval/corpus/falsehits/works.tsv --out eval/corpus/falsehits --picks eval/work/falsehits-picks.jsonl.gz --tasks eval/work/falsehits-tasks.json --cache eval/work/live-cache [--max-references 30] [--dictionary <file>]`.
  It writes `manifest.tsv` (strata `FALSEHIT_CASE`, `FALSEHIT_COUNTER`; the row's split), the picks and the Label Studio
  tasks the way `live-select` does (same config `eval/labelstudio/config-live.xml`, two predictions: `draft` from
  `draft(...)` with production's main subjects minus the wrong word, and `pretag`), and puts
  "expected wrong: <word>" or "expected right: <word>" into `data.reviewNotes`.

- [ ] **Step 1: Write `works.tsv`** with the rows known today:

| workId | word | role | split |
|---|---|---|---|
| 2221327, 136395 | Multiplex | CASE | dev |
| 2112277, 291313, 2027957 | Scopus | CASE | dev |
| 2522165, 164268, 27945, 35092 | Osca | CASE | dev |
| 100843, 2349222 | Sousa | CASE | dev |
| 2221303 | Fraxinus | CASE | dev |
| 2221298 | Xenium | CASE | test |

  Add by reading the API (`/api/works?name=<id>&limit=20`, ids in `docs/false-hits.md`): two more Xenium works (name
  190672); two COUNTER works each of *Scopus umbretta* (647966) and *Sousa chinensis* (152253), one of them with a lone
  "Scopus" / "Sousa" in its abstract, split dev; two COUNTER works whose title or abstract has a real genus right before
  a word of `TermWords` (Task 4), and one with a title in capitals that names a taxon, split dev.

- [ ] **Step 2: Write the failing tests**

```java
@Test void excerptKeepsCaseBlocksAndCapsReferences() {
  // text: b1 TITLE, b2 ABSTRACT, b3 PARAGRAPH "Methods.", b4 PARAGRAPH "Indexed in Scopus.", b5 CAPTION "A map.",
  // then REFERENCE b6..b45 ("Ref n."), b40 = "A review of Scopus records."; licence cc-by
  Document d = FalseHitsSelector.excerpt(work, "Scopus", 30);
  List<String> ids = d.blocks().stream().map(Block::id).toList();
  assertThat(ids).startsWith("b1", "b2", "b4");
  assertThat(ids).doesNotContain("b3", "b5");
  assertThat(ids.stream().filter(i -> Integer.parseInt(i.substring(1)) >= 6)).hasSize(30).contains("b40", "b6", "b34").doesNotContain("b35");
  assertThat(ids).isSortedAccordingTo(Comparator.comparingInt(i -> Integer.parseInt(i.substring(1))));
}
@Test void closedLicenceGivesTitleAndAbstractOnly() { /* licence cc-by-nc-nd, same text: blocks TITLE, ABSTRACT */ }
@Test void draftDropsTheWrongWordOfACase() {
  // mentions named "Scopus", "Scopus data", "Betula pendula"
  assertThat(FalseHitsSelector.draft(ms, new Row(1, "Scopus", Role.CASE, "dev", ""))).extracting(Mention::name).containsExactly("Betula pendula");
  assertThat(FalseHitsSelector.draft(ms, new Row(1, "Scopus", Role.COUNTER, "dev", ""))).hasSize(3);
}
@Test void allCapsVerbatimIsMatchedByItsStoredName() { /* mention name "Osca", verbatim "OSCA", word "Osca": dropped */ }
```

- [ ] **Step 3: Run, expect FAIL; implement; run, expect PASS.**
- [ ] **Step 4: Write `eval/scripts/homonym-census.sql`** (read-only; Markus runs it on production):

```sql
-- Genus uninomials by works, with the share of their works that hold no species of the genus and no marked mention.
WITH g AS (
  SELECT ns.id, ns.name, wn.work_id, wn.main_subject,
    NOT EXISTS (SELECT 1 FROM work_name o JOIN name_string os ON os.id = o.name_string_id
                WHERE o.work_id = wn.work_id AND NOT o.only_reference AND os.name LIKE ns.name || ' %') AS no_species,
    EXISTS (SELECT 1 FROM mention m WHERE m.work_id = wn.work_id AND m.name_string_id = ns.id
            AND m.evidence->'generators' ?| array['ITALIC','TAXON_MARKUP']) AS marked
  FROM name_string ns JOIN work_name wn ON wn.name_string_id = ns.id
  WHERE ns.kind = 'UNINOMIAL' AND ns.rank = 'GENUS' AND NOT wn.only_reference
    AND ns.id IN (SELECT name_string_id FROM work_name GROUP BY 1 HAVING count(*) >= 10))
SELECT id, name, count(*) AS works, count(*) FILTER (WHERE main_subject) AS main,
  round(avg(no_species::int), 2) AS no_species_share, round(avg(marked::int), 2) AS marked_share
FROM g GROUP BY id, name
HAVING avg(no_species::int) >= 0.8 AND avg(marked::int) <= 0.05
ORDER BY count(*) DESC LIMIT 300;
```

- [ ] **Step 5: Write `eval/corpus/falsehits/README.md`** (purpose, `works.tsv`, excerpts, the split by word, the
  annotation steps as in `eval/corpus/live/README.md`, "recall in reference lists is measured nowhere else") **and commit**
  (`feat(eval): the falsehits regression corpus: works, excerpts, drafts; the homonym census query`).
- [ ] **Step 6: Hand-over to Markus (blocking).** Give him the census query. From its result, read the top rows on
  garrulus.app, list the homonyms (name, what it is, two work ids each) and add them to `works.tsv`: product, gene-family
  and surname words into test (at least one of each), the rest alternating dev and test, always all works of a word in
  one split. Run `falsehits-select`, give Markus `eval/work/falsehits-tasks.json` to check in Label Studio (names and
  main subjects), then
  `ls-import --export eval/work/ls-export-falsehits.json --manifest eval/corpus/falsehits/manifest.tsv --out eval/corpus/falsehits/gold.jsonl.gz`,
  read `eval/work/ls-import-inferred.tsv`, and commit manifest and gold
  (`feat(eval): falsehits gold, <n> documents, checked by Markus`).

---

### Task 3: Baselines on dictionary 317037

**Files:** new reports under `eval/reports/` (label `base317037`).

- [ ] **Step 1: Run** `run --finder pipeline --label base317037 --match STRICT` for: curated dev and test (mode A),
  pensoft dev and test (mode A; mode B with `--cache-only`, GROBID not needed for cached TEI), falsehits dev and test.
  Known value: Pensoft test A names P .963, R .954, F1 .958. This must run before Task 4: only now is the code
  production's finder.
- [ ] **Step 1b: Live test baseline, unread.** Run `--corpus eval/corpus/live --split test` with the same label now, for
  the same reason, with `--out eval/work/live-baseline`. Do not open the report and do not copy its numbers anywhere
  until Task 13; it is not committed before then.
- [ ] **Step 2: Record the names rows in `docs/judging.md`** under a new heading "False hits (2026-12)", with the note
  that 316691 is lost and 317037 gives the same Pensoft test A score, **and commit** the reports and the doc
  (`docs(eval): baselines on XR 317037 before the false-hit work`).

---

### Task 4: Species-epithet rule

**Files:**
- Create: `finder-core/.../pipeline/TermWords.java`, `finder-core/.../pipeline/SpeciesEpithetRule.java`
- Modify: `NameShape.java` (`Rules`, `follow`), `DictionaryGenerator.java`, `ShapeGenerator.java`, `EpithetGuard.java`,
  `PipelineConfig.java`, `pipeline-defaults.json`, `PipelineNameFinder.java` (passes rule and language)
- Test: `SpeciesEpithetRuleTest.java`, additions to `EpithetGuardTest`, `DictionaryGeneratorTest`, `PipelineConfigTest`

**Interfaces:**
- `TermWords.WORDS : Set<String>` (lower case) and `TermWords.is(String word) : boolean` (any case). Start with: pcr,
  qpcr, assay, assays, panel, panels, kit, kits, platform, platforms, software, database, databases, data, dataset,
  datasets, records, search, analysis, analyses, sequencing, genome, genomes, gene, genes, protein, proteins, serum,
  doi, array, arrays, pipeline, algorithm, package, server, toolbox, index. Extend from dev documents only.
- `SpeciesEpithetRule(ColDictionary dict, CommonWords words, Set<String> vouchedPairs)`;
  `static Set<String> vouchedPairs(Document doc) : Set<String>` ("Genus epithet" of every capitalised word plus
  lower-case word that is wholly italic there, or that an act marker of `NameShape.actMarkers` follows after whitespace);
  `boolean keeps(String genus, Token epithet, Block b, int[] cps, NameShape.Markers markers)`.
  `keeps` is false only when all hold: the epithet token is not italic; the word is in `words` or `TermWords`; `genus`
  is an abbreviation and the word is in `TermWords`, or `genus` is a full word and `!dict.isBinomial(genus, word)`;
  no act marker follows the epithet after whitespace; `"genus word"` is not in `vouchedPairs`.
- `NameShape.Rules` gains a last component `BiPredicate<String, Token> speciesEpithet` (genus token text, epithet token);
  `follow` ends the run before a first epithet it rejects. `EpithetGuard` cuts a first epithet the rule rejects; a
  candidate cut to its genus keeps generator GNFINDER, loses feature `oddsLog10` (gnfinder vouched for a pair that is
  none) and has `cardinality` 1; an abbreviation cut to its genus is dropped, as today.
- `PipelineConfig` gains `boolean speciesEpithetRule` (JSON key `speciesEpithetRule`, default `true`); `false` restores
  today's behaviour everywhere. `words` are those of the document's language (`PipelineNameFinder.commonWords`).
- Publisher-tagged names are untouched: the `MarkupGenerator`'s candidates do not pass through the rule.

- [ ] **Step 1: Write the failing tests** (dictionary TSV: genera Scopus, Fraxinus, Multiplex, Xus, Carabus; species
  Scopus umbretta, Fraxinus excelsior, Xus major; epithets data, records, serum, showing, alba, doi exist under
  other genera so `isEpithet` is true for them; likewise viele):

```java
@Test void commonWordEpithetOfAnUnknownPairIsCut() {
  assertThat(dictionaryNames("A bibliometric analysis of Scopus data for 2010.")).containsExactly("Scopus");
  assertThat(dictionaryNames("Crataegus, and Fraxinus showing the highest reads.")).contains("Fraxinus").doesNotContain("Fraxinus showing");
}
@Test void colPairStays() { assertThat(dictionaryNames("Xus major was common.")).containsExactly("Xus major"); }
@Test void italicPairStays() { assertThat(dictionaryNames(italic("Xus alba"), " was common.")).containsExactly("Xus alba"); }
@Test void newSpeciesStaysAtItsMarkerAndElsewhere() {   // Review Focus 3
  assertThat(dictionaryNames("Xus alba sp. nov. is described. Xus alba differs from Xus major."))
      .containsExactly("Xus alba", "Xus alba", "Xus major");
}
@Test void methodWordAfterAnAbbreviationLeavesNothing() {
  // a space before "S." on purpose: the page-number case without it is Task 5's
  assertThat(dictionaryNames("Advances in Nutrition. 2015;6:293S–301 S. doi: 10.3945.")).isEmpty();
}
@Test void theDocumentsLanguageDecides() {               // Review Focus 1
  assertThat(dictionaryNames("de", "Carabus viele Arten sind bekannt.")).containsExactly("Carabus");
  assertThat(dictionaryNames("en", "Carabus viele is a name.")).containsExactly("Carabus viele");
}
// EpithetGuardTest
@Test void gnfinderPairCutToItsGenusLosesTheOdds() {
  String t = "A bibliometric analysis of Scopus data for 2010.";
  Candidate c = guard(t, gn(t, "Scopus data", 2)).get(0);
  assertThat(c.verbatim()).isEqualTo("Scopus");
  assertThat(c.generator()).isEqualTo(Generator.GNFINDER);
  assertThat(c.features()).doesNotContainKey("oddsLog10").containsEntry("cardinality", 1);
}
// PipelineConfigTest
@Test void speciesEpithetRuleDefaultsToTrueAndIsPartOfTheHash() {
  assertThat(PipelineConfig.defaults().speciesEpithetRule()).isTrue();
  assertThat(PipelineConfig.load("{\"speciesEpithetRule\":false}").configHash()).isNotEqualTo(PipelineConfig.defaults().configHash());
}
```

- [ ] **Step 2: Run, expect FAIL; implement; run the finder-core tests, expect PASS** (existing tests that relied on a
  common-word epithet of an unknown pair are updated to the new behaviour, each with a line saying why).
- [ ] **Step 3: Gate.** Package, then run pensoft dev A, pensoft dev B (`--cache-only`) and curated dev twice each: the
  defaults (`--label rule-on`) and `FINDER_CONFIG` = `{"speciesEpithetRule":false}` (`--label rule-off`). From the
  reports' binomial rows take false negatives and false positives of both. **Stop and report to Markus** if on any
  target the rule adds more false negatives than it removes false positives; else write the six pairs of counts into
  `docs/judging.md`.
- [ ] **Step 4: Commit** (`feat(finder): a common or method word after a genus is no species epithet unless COL knows the pair`).

---

### Task 5: Abbreviations after a digit, author particles

**Files:**
- Modify: `NameShape.java`, `DictionaryGenerator.java`, `ShapeGenerator.java`, `EpithetGuard.java`
- Test: additions to `NameShapeTest`, `DictionaryGeneratorTest`, `EpithetGuardTest`

**Interfaces:**
- `NameShape.startsAbbreviation(int[] cps, int start) : boolean`: false when the code point before `start` is a letter or
  a digit. The dictionary and SHAPE generators call it before reading a token as an abbreviated genus; the
  `EpithetGuard` drops a gnfinder candidate with an abbreviated genus that fails it.
- `NameShape.PARTICLES : Set<String>` = de, van, von, der, den, di, da, du, le, la, del, zu, ter; never an epithet
  (joined into the existing non-epithet check).

- [ ] **Step 1: Write the failing tests**

```java
@Test void abbreviationNeverStartsInsideANumber() {
  assertThat(dictionaryNames("Advances in Nutrition. 2015;6:293S–301S. aureus 10.3945.")).isEmpty();   // "S. aureus" after "301"
  assertThat(dictionaryNames("Immune evasion by S. aureus was shown.")).containsExactly("S. aureus");
}
@Test void authorParticleIsNoEpithet() {
  assertThat(dictionaryNames("Sousa da Silva, A. W. & Vranken, W. F. wrote it.")).containsExactly("Sousa");
  String t = "Sousa da Silva, A. W. wrote it.";
  assertThat(guard(t, gn(t, "Sousa da", 2))).extracting(Candidate::verbatim).containsExactly("Sousa");
}
```

- [ ] **Step 2: Run, expect FAIL; implement; run finder-core tests, expect PASS.**
- [ ] **Step 3: Commit** (`fix(finder): no abbreviated genus inside a page number, no author particle as an epithet`).

---

### Task 6: Abbreviation expansion

**Files:**
- Modify: `AbbreviationExpander.java`, `PipelineNameFinder.java` (`finish`, `mention`)
- Test: additions to `AbbreviationExpanderTest`, `PipelineNameFinderTest`

**Interfaces:**
- Constructor unchanged: `AbbreviationExpander(BiPredicate<String, String> knownBinomial)`.
- A lone genus is a source for an abbreviation only if `knownBinomial.test(genus, epithet)`, or a new-name act marker
  follows the abbreviation (as `FeatureExtractor.newActAfter` decides, distance 40), or the lone genus is italic or
  publisher-tagged on exactly its span (gnfinder alone no longer suffices for this).
- For a binomial abbreviation, if the matching sources of any tier include genera whose pair with the epithet COL knows,
  only those genera compete (then the existing order: same epithet, binomials, lone genera; most recent preceding, else
  first following; same-block ambiguity as today).
- `finish`: an accepted candidate with feature `expandedFromSpan` whose source candidate was judged and rejected comes
  out with `name` and hint `canonical` equal to feature `expandedFrom` (the abbreviated name) and without hint
  `expandedFrom`. A source that is certain or accepted, or that is not among the candidates, changes nothing.

- [ ] **Step 1: Write the failing tests**

```java
// AbbreviationExpanderTest (helpers as in the class: candidates with generators and dictHit)
@Test void loneGenusNeedsTheColPair() {
  assertThat(expandWith(noPairs, lone("Scopus"), abbr("S. aureus"))).extracting(MergedCandidate::name).containsExactly("Scopus", "S. aureus");
  assertThat(expandWith(pairs("Sousa chinensis"), lone("Sousa"), abbr("S. chinensis"))).extracting(MergedCandidate::name).contains("Sousa chinensis");
}
@Test void colPairBeatsABinomialOfAnotherGenus() {
  assertThat(expandWith(pairs("Sousa chinensis", "Scopus umbretta"), binomial("Scopus umbretta"), lone("Sousa"), abbr("S. chinensis")))
      .extracting(MergedCandidate::name).containsExactly("Scopus umbretta", "Sousa", "Sousa chinensis");
}
@Test void italicLoneGenusOrANewSpeciesStillExpand() {
  assertThat(expandWith(noPairs, italicLone("Carabus"), abbr("C. newi"))).extracting(MergedCandidate::name).contains("Carabus newi");
  assertThat(expandWith(noPairs, "The genus Carabus is revised. C. newi sp. nov. is described.")).contains("Carabus newi");
}
// PipelineNameFinderTest
@Test void expansionFromARejectedSourceIsUndone() {       // also Review Focus 4: the source follows the abbreviation
  // a judge that rejects every uninomial; "S. cerevisiae" precedes a lone, italic "Sousa"
  FinderResult r = finish(prepared, rejectUninomials);
  Mention m = r.mentions().stream().filter(x -> x.verbatim().equals("S. cerevisiae")).findFirst().orElseThrow();
  assertThat(m.name()).isEqualTo("S. cerevisiae");
  assertThat(m.hints()).containsEntry("canonical", "S. cerevisiae").doesNotContainKey("expandedFrom");
  assertThat(m.kind()).isEqualTo(NameKind.ABBREVIATED);
}
```

- [ ] **Step 2: Run, expect FAIL; implement; run finder-core tests, expect PASS** (existing lone-genus expansion tests
  that have no COL pair get one, or an italic source; say so in each).
- [ ] **Step 3: Check on production text:** `explain --work 2349222 --match 'cerevisiae'` prints the name `S. cerevisiae`.
- [ ] **Step 4: Commit** (`fix(finder): an abbreviation expands to a lone genus only with a COL pair, and never from a rejected source`).

---

### Task 7: Evidence for capitals (`capsInMixedCase`, `symbolNearby`)

**Files:**
- Modify: `CandidateFeatures.java`, `ThresholdJudge.java`, `FeatureExtractor.java`, `DocumentEvidence.java`
- Test: additions to `FeatureExtractorTest`, `DocumentEvidenceTest`, `ThresholdJudgeTest`

**Interfaces:**
- `CandidateFeatures` gains, in this order after `exampleCueBefore`: `capsInMixedCase, symbolNearby, termWordFollows,
  listedWithNonNames, listedWithNames, authorPosition, product` (all boolean), with one convenience constructor
  "without the false-hit features (false)". `ThresholdJudge.FEATURES` and `vector` gain the same seven names in that
  order. Tasks 8 and 9 fill the last five; until then they are false.
- `FeatureExtractor.capsInMixedCase(int[] cps, int start, int end) : boolean`: the span's first word has at least two
  letters and no lower-case letter, and fewer than half of the block's words of two letters or more are all-caps.
- `DocumentEvidence.symbolNearby(ParsedCandidate p) : boolean`: the first word W of the span is all-caps with at least
  three letters, and some whitespace-delimited token of the document other than W contains W and is W with a prefix of
  one to four letters that has a lower-case letter, and/or a suffix that starts with a digit ("BpOSCA1.2", "CsOSCA",
  "OSCA1"; not "COSCA", not "OSCA-like").

- [ ] **Step 1: Write the failing tests**

```java
@Test void capsInMixedCase() {
  assertThat(caps("Genome-wide identification of the OSCA family in Betula platyphylla", "OSCA")).isTrue();
  assertThat(caps("EFFECT OF CARABUS EXTRACTS ON GROWTH", "CARABUS")).isFalse();     // Review Focus 2
  assertThat(caps("Records of Carabus in Europe", "Carabus")).isFalse();
  assertThat(caps("Vitamin C in Rosa", "C")).isFalse();
}
@Test void symbolNearby() {
  assertThat(symbol("The OSCA family; BpOSCA1.2 interacts.", "OSCA")).isTrue();
  assertThat(symbol("CsOSCA genes and the OSCA family.", "OSCA")).isTrue();
  assertThat(symbol("The OSCA family of Betula.", "OSCA")).isFalse();
  assertThat(symbol("COSCA and OSCA-like and OSCA.", "OSCA")).isFalse();
  assertThat(symbol("Carabus1 and Carabus.", "Carabus")).isFalse();
}
@Test void judgeKnowsTheNewFeatures() {
  assertThat(ThresholdJudge.FEATURES).containsSubsequence("exampleCueBefore", "capsInMixedCase", "symbolNearby",
      "termWordFollows", "listedWithNonNames", "listedWithNames", "authorPosition", "product");
}
```

- [ ] **Step 2: Run, expect FAIL; implement; run finder-core and eval tests, expect PASS** (the weights file is
  unchanged, so no score moves; `JudgeTrainer` picks the features up from `FEATURES`).
- [ ] **Step 3: Commit** (`feat(finder): judge evidence for an all-caps word in mixed-case text and a gene symbol built on it`).

---

### Task 8: Evidence from context (`termWordFollows`, `listedWithNonNames`, `listedWithNames`, `authorPosition`, hint `rankWord`)

**Files:**
- Create: `finder-core/.../pipeline/Enumerations.java`
- Modify: `FeatureExtractor.java`, `PipelineNameFinder.java`, `finder-api/src/main/resources/finder-api.yaml`
- Test: `EnumerationsTest.java`, additions to `FeatureExtractorTest`, `PipelineNameFinderTest`

**Interfaces:**
- `FeatureExtractor.termWordFollows(int[] cps, int end) : boolean`: the word after the span, after whitespace only, is in `TermWords`.
- `Enumerations.neighbours(int[] cps, int start, int end) : List<int[]>`: for a one-word span, the `[start, end)` of the
  first word of the item before and of the item after it in an enumeration. Items are separated by `,`, `, and`, `, or`,
  `and`, `or`, `&`; an item starts with a capitalised word. No neighbour on a side where the separator or the
  capitalised word is missing; a multi-word span has none.
- `FeatureExtractor.ListContext(Map<String, List<int[]>> candidateSpans, Predicate<String> colName)` with
  `ListContext.EMPTY`; a new `FeatureExtractor` constructor takes it. `candidateSpans` are the parsed candidates' spans
  by block; `colName` is `w -> dict.isGenus(w) || dict.isUninomial(w)`.
  - `listedWithNonNames`: some neighbour's first word starts no candidate and is no `colName`.
  - `listedWithNames`: some neighbour's first word starts a candidate or is a `colName`.
  - `authorPosition`: a one-word span that starts, after whitespace only, where a multi-word candidate of the block ends.
- `PipelineNameFinder.mention`: hint `rankWord` = `"true"` when the candidate's `rankWordAgrees` is true; documented in
  `finder-api.yaml` with the other hints.

- [ ] **Step 1: Write the failing tests**

```java
// EnumerationsTest (firstWords = the neighbours' text)
@Test void neighboursOfAListItem() {
  assertThat(firstWords("PubMed, Scopus, and Web of Science were searched", "Scopus")).containsExactly("PubMed", "Web");
  assertThat(firstWords("databases (e.g., Scopus, Google Scholar) or", "Scopus")).containsExactly("Google");
  assertThat(firstWords("annonae Sousa, Lofego, and Gondim Jr., with", "Sousa")).containsExactly("Lofego");
  assertThat(firstWords("with Borago, Crataegus, and Fraxinus showing", "Fraxinus")).containsExactly("Crataegus");
  assertThat(firstWords("indexed in Scopus between 2010 and 2025", "Scopus")).isEmpty();
  assertThat(firstWords("Scopus, which is large", "Scopus")).isEmpty();
}
// FeatureExtractorTest (colName knows Borago, Crataegus, Fraxinus, Scopus, Sousa; candidates as given)
@Test void listCompany() {
  assertThat(features("PubMed, Scopus, and Web of Science", "Scopus").listedWithNonNames()).isTrue();
  assertThat(features("PubMed, Scopus, and Web of Science", "Scopus").listedWithNames()).isFalse();
  assertThat(features("Borago, Crataegus, and Fraxinus were", "Fraxinus").listedWithNames()).isTrue();
  assertThat(features("Borago, Crataegus, and Fraxinus were", "Fraxinus").listedWithNonNames()).isFalse();
}
@Test void termWordFollows() {
  assertThat(FeatureExtractor.termWordFollows(cps("a Multiplex PCR Pneumonia Panel"), endOf("Multiplex"))).isTrue();
  assertThat(FeatureExtractor.termWordFollows(cps("the Scopus database, the"), endOf("Scopus"))).isTrue();
  assertThat(FeatureExtractor.termWordFollows(cps("Scopus umbretta nests"), endOf("Scopus"))).isFalse();
}
@Test void authorPosition() {
  // candidates: "Daidalotarsonemus annonae" and "Sousa"
  assertThat(features("identified: Daidalotarsonemus annonae Sousa, Lofego, and Gondim Jr.", "Sousa").authorPosition()).isTrue();
  assertThat(features("In coastal Sousa populations", "Sousa").authorPosition()).isFalse();
}
// PipelineNameFinderTest
@Test void rankWordHint() { /* "The genus Sousa is revised.": mention Sousa has hint rankWord=true; "Sousa is revised." has none */ }
```

- [ ] **Step 2: Run, expect FAIL; implement; run finder-core and eval tests, expect PASS.**
- [ ] **Step 3: Commit** (`feat(finder): judge evidence from a method word after a name, its company in a list and the author position`).

---

### Task 9: Product list (`product`)

**Files:**
- Create: `finder-core/src/main/resources/org/catalogueoflife/garrulus/finder/dict/product-words-v1.txt`,
  `finder-core/.../dict/ProductWords.java`
- Modify: `PipelineConfig.java`, `pipeline-defaults.json`, `PipelineNameFinder.java`, `FeatureExtractor.java`
- Test: `ProductWordsTest.java`, additions to `FeatureExtractorTest`, `PipelineConfigTest`

**Interfaces:**
- The spec asks for a third list inside the binary lexicon. This plan keeps it a text resource instead, so the surname
  and place lists need no rebuild on a new XR; the spec's intent (a reviewed file in the repository, a trained feature,
  a new name for a changed list) is unchanged.
- File format: one word per line as a genus is written ("Scopus"), `#` starts a comment; a trailing comment says what
  it is. Content now: the dev words of `works.tsv` that are products, databases, platforms, software or gene families
  (Scopus, Multiplex, Osca and the dev words of the census). **No word of the test split** until Task 13.
- `ProductWords.load(String name) : ProductWords` (resource `<name>.txt`, once per JVM, `IllegalStateException` when
  missing), `ProductWords.EMPTY`, `contains(String word) : boolean` ignoring case.
- `PipelineConfig` gains `String products` (JSON key `products`, default `"product-words-v1"`, required non-blank).
- `product`: the span's first word, unless an abbreviation, is in the list.

- [ ] **Step 1: Write the failing tests**

```java
@Test void containsIgnoresCase() {
  ProductWords p = ProductWords.load("product-words-v1");
  assertThat(p.contains("Scopus")).isTrue();
  assertThat(p.contains("OSCA")).isTrue();
  assertThat(p.contains("Carabus")).isFalse();
  assertThat(p.contains(null)).isFalse();
}
@Test void missingResourceNamesIt() {
  assertThatThrownBy(() -> ProductWords.load("nope")).isInstanceOf(IllegalStateException.class).hasMessageContaining("nope.txt");
}
@Test void productFeature() {
  assertThat(features("indexed in Scopus between 2010", "Scopus").product()).isTrue();
  assertThat(features("the hamerkop Scopus umbretta nests", "Scopus umbretta").product()).isTrue();   // evidence, not a block
  assertThat(features("S. umbretta nests", "S. umbretta").product()).isFalse();
}
@Test void productsIsPartOfTheHash() {
  assertThat(PipelineConfig.load("{\"products\":\"x\"}").configHash()).isNotEqualTo(PipelineConfig.defaults().configHash());
}
```

- [ ] **Step 2: Run, expect FAIL; implement; run finder-core and eval tests, expect PASS.**
- [ ] **Step 3: Commit** (`feat(finder): a list of product, database and gene-family names that are COL genera, as judge evidence`).

---

### Task 10: Train the judge

**Files:**
- Modify: `eval/.../tune/JudgeTrainer.java`, `EvalCli.java` (`train-judge --weight`), `pipeline-defaults.json`
- Create: `eval/configs/falsehits-1.json` (and `-2`, … for further fits), reports under `eval/reports/`
- Test: additions to `eval/src/test/java/org/catalogueoflife/garrulus/eval/tune/JudgeTrainerTest.java`

**Interfaces:**
- `train-judge --weight <corpus directory name>=<factor>` (repeatable): the examples of that corpus's targets weigh
  `factor` times as much in the fit and in cross-validation. `JudgeTrainer.weighted(List<Example> ex, double factor) : List<Example>`.

- [ ] **Step 1: Write the failing test**

```java
@Test void weightedScalesEveryExample() {
  List<Example> ex = List.of(new Example("d1", new double[] {1}, true, 1.0, 0), new Example("d2", new double[] {0}, false, 0.5, 0));
  assertThat(JudgeTrainer.weighted(ex, 4)).extracting(Example::weight).containsExactly(4.0, 2.0);
  assertThat(JudgeTrainer.weighted(ex, 4)).extracting(Example::docId).containsExactly("d1", "d2");
}
```

- [ ] **Step 2: Run, expect FAIL; implement the option; run, expect PASS.**
- [ ] **Step 3: Fit, pooled as base-final3** (gnfinder and GROBID's cache as in `docs/judging.md`):
  `train-judge --corpus eval/corpus/curated --corpus eval/corpus/pensoft --corpus eval/corpus/live --corpus eval/corpus/falsehits --mode-b --test`.
  Save the printed overrides as `eval/configs/falsehits-1.json`.
- [ ] **Step 4: Check the dev cases** with `FINDER_CONFIG=eval/configs/falsehits-1.json run --corpus eval/corpus/falsehits --split dev --label falsehits-1`
  and `explain --corpus eval/corpus/falsehits --doc <docId>` on each document that still has a false positive or a
  missed counter-example. Allowed next steps, in this order: `--weight falsehits=<n>` (try 5, 20, 50; keep the smallest
  that clears dev), a fix of a feature's definition, a word added from a dev document. Not allowed: a hand-set weight,
  anything read from a test document. Each fit gets its own config file and label.
- [ ] **Step 5: Score** the chosen config on curated test, pensoft test A and B and falsehits test, and
  `compare --base <base317037 report.json> --new <report.json>` for each. **Stop and report to Markus** if a target is
  significantly worse, a counter-example name of the falsehits test split is lost (its `FALSEHIT_COUNTER` documents'
  false negatives), or a dev case cannot be cleared with the allowed steps.
- [ ] **Step 5b: Prune.** Refit once without each of the seven features whose learned weight is within ±0.3 of zero. If
  no dev case comes back and no target moves by more than .001, drop that feature from `CandidateFeatures`,
  `ThresholdJudge` and `FeatureExtractor`; else keep it and say why in `docs/judging.md`.
- [ ] **Step 6: Copy the chosen overrides into `pipeline-defaults.json`**, run `mvn -o -B -pl finder-core,eval -am test`,
  write the results into `docs/judging.md` (the table of fits, the learned weights of the seven features and of
  `blockType.REFERENCE`, the falsehits test names still accepted, as reported not blocking), **and commit** config,
  reports and doc (`feat(finder): judge retrained with the false-hit evidence (falsehits-<n>)`).

---

### Task 11: Genus guard

**Files:**
- Create: `finder-core/.../salience/GenusGuard.java`, `indexer/.../index/MentionEvidence.java`
- Modify: `indexer/.../finder/FindNamesHandler.java` (evidence JSON), `indexer/.../index/WorkIndexer.java`,
  `indexer/src/main/resources/application.yml`, `README.md`, `eval/.../tune/SalienceTuner.java`, `EvalCli.java` (`tune-salience --genus-guard`)
- Test: `finder-core/.../salience/GenusGuardTest.java`, `indexer/.../index/MentionEvidenceTest.java`, an IT beside `RescoreHandlerIT`

**Interfaces:**
- `GenusGuard.Name(String key, String name, String kind, @Nullable String rank)`;
  `GenusGuard.MentionView(String key, String blockType, @Nullable String actType, boolean marked, boolean rankWord)`;
  `GenusGuard.unsupported(List<Name> names, List<MentionView> mentions) : Set<String>` (keys).
  A name is checked when `kind` is `UNINOMIAL` and `rank` is `GENUS` (the parsed rank; the spec's "or the matched
  usage's" is dropped, the indexer has no usage rank at hand). It is supported when a mention of it outside REFERENCE
  blocks has an act, is `marked` or has `rankWord`, or when another name with a mention outside REFERENCE blocks starts
  with its name and a space. Everything else is never in the result.
- `MentionEvidence.marked(String evidenceJson) : boolean` (generators hold ITALIC or TAXON_MARKUP),
  `MentionEvidence.rankWord(String evidenceJson) : boolean`; both false for `{}` and for unreadable JSON.
- `FindNamesHandler` writes the mention's `Evidence` as today plus `"rankWord":true` when the mention has that hint. No
  migration: `mention.evidence` is jsonb and nothing reads it back but the guard.
- `WorkIndexer.aggregate`: `main_subject` additionally needs the name's key not to be in `unsupported(...)` when the
  guard is on; salience is stored unchanged; an unsupported genus adds no code and no taxgroup. Property
  `garrulus.salience.genus-guard` (default `true`), a constructor argument of `WorkIndexer`, not part of `SalienceProperties`.
- `tune-salience --genus-guard`: main subjects are those of the salience minus `unsupported`; with `--eval-only` it also
  prints each document's false-positive and demoted gold main subjects.

- [ ] **Step 1: Write the failing tests**

```java
// GenusGuardTest: n(key, name, kind, rank), m(key, blockType, actType, marked, rankWord)
@Test void aLoneGenusNothingSupportsIsUnsupported() {
  assertThat(unsupported(List.of(n("1", "Scopus", "UNINOMIAL", "GENUS")), List.of(m("1", "ABSTRACT", null, false, false)))).containsExactly("1");
}
@Test void aSpeciesOfTheGenusSupportsIt() {                 // Review Focus 5
  for (String species : List.of("Carabus monilis", "Carabus (Morphocarabus) monilis")) {
    assertThat(unsupported(List.of(n("1", "Carabus", "UNINOMIAL", "GENUS"), n("2", species, "BINOMIAL", "SPECIES")),
        List.of(m("1", "TITLE", null, false, false), m("2", "ABSTRACT", null, false, false)))).isEmpty();
  }
}
@Test void aSpeciesOnlyInTheReferencesDoesNot() {
  assertThat(unsupported(List.of(n("1", "Sousa", "UNINOMIAL", "GENUS"), n("2", "Sousa chinensis", "BINOMIAL", "SPECIES")),
      List.of(m("1", "ABSTRACT", null, false, false), m("2", "REFERENCE", null, false, false)))).containsExactly("1");
}
@Test void italicsAnActOrARankWordSupport() {
  for (var mv : List.of(m("1", "ABSTRACT", null, true, false), m("1", "ABSTRACT", "GEN_NOV", false, false), m("1", "TITLE", null, false, true))) {
    assertThat(unsupported(List.of(n("1", "Sousa", "UNINOMIAL", "GENUS")), List.of(mv))).isEmpty();
  }
}
@Test void otherRanksAndKindsAreNeverChecked() {
  assertThat(unsupported(List.of(n("1", "Carabidae", "UNINOMIAL", "FAMILY"), n("2", "Scopus data", "BINOMIAL", "SPECIES"),
      n("3", "Xus", "UNINOMIAL", null)), List.of(m("1", "TITLE", null, false, false), m("2", "TITLE", null, false, false),
      m("3", "TITLE", null, false, false)))).isEmpty();
}
@Test void aGenusWhoseNameIsAPrefixOfAnotherGenusIsNotSupportedByIt() {
  assertThat(unsupported(List.of(n("1", "Osca", "UNINOMIAL", "GENUS"), n("2", "Oscarella lobularis", "BINOMIAL", "SPECIES")),
      List.of(m("1", "TITLE", null, false, false), m("2", "TITLE", null, false, false)))).containsExactly("1");
}
// MentionEvidenceTest
@Test void readsGeneratorsAndRankWord() {
  assertThat(MentionEvidence.marked("{\"generators\":[\"GNFINDER\",\"ITALIC\"]}")).isTrue();
  assertThat(MentionEvidence.marked("{\"generators\":[\"GNFINDER\",\"DICTIONARY\"]}")).isFalse();
  assertThat(MentionEvidence.rankWord("{\"generators\":[],\"rankWord\":true}")).isTrue();
  assertThat(MentionEvidence.rankWord("{}")).isFalse();
  assertThat(MentionEvidence.marked("not json")).isFalse();
}
```

  The IT indexes one work with a lone genus mention in the abstract and no species: `work_name.main_subject` is false and
  the work has no taxgroup from it with the guard on; true with `garrulus.salience.genus-guard=false`.

- [ ] **Step 2: Run, expect FAIL; implement; run the unit tests, expect PASS; run the IT** (`mvn -B -pl indexer -am verify -Dit.test=<Class>`; needs Docker).
- [ ] **Step 3: Measure on the gold:** `tune-salience --corpus eval/corpus/falsehits --split dev,test --eval-only --genus-guard`
  must list no wrong word of `works.tsv` among the main subjects; record its demoted gold main subjects, and those of
  the curated set, in `docs/judging.md`.
- [ ] **Step 4: Update `README.md`** (configuration), `docs/indexing.md` (salience: the guard, its four supports)
  **and commit** (`feat: a genus nothing in the work supports is never a main subject`).

---

### Task 12: The guard's cost on production (gate)

**Files:** Create `eval/scripts/guard-cost.sql`; a note in `docs/judging.md`.

- [ ] **Step 1: Write the query** (read-only; stored data only, so without the rank-word support, which exists only
  after the rollout: the count is an upper bound):

```sql
CREATE TEMP TABLE genus_main AS
  SELECT wn.work_id, ns.id AS name_id, ns.name FROM work_name wn JOIN name_string ns ON ns.id = wn.name_string_id
  WHERE wn.main_subject AND ns.kind = 'UNINOMIAL' AND ns.rank = 'GENUS';
CREATE TEMP TABLE demoted AS
  SELECT g.* FROM genus_main g
  WHERE NOT EXISTS (SELECT 1 FROM work_name o JOIN name_string os ON os.id = o.name_string_id
                    WHERE o.work_id = g.work_id AND NOT o.only_reference AND os.name LIKE g.name || ' %')
    AND NOT EXISTS (SELECT 1 FROM mention m WHERE m.work_id = g.work_id AND m.name_string_id = g.name_id
                    AND m.block_type <> 'REFERENCE'
                    AND (m.act_type IS NOT NULL OR m.evidence->'generators' ?| array['ITALIC','TAXON_MARKUP']));
SELECT (SELECT count(*) FROM genus_main) AS genus_main, (SELECT count(*) FROM demoted) AS demoted;
SELECT work_id, name FROM demoted ORDER BY random() LIMIT 50;
```

- [ ] **Step 2: Hand it to Markus; with his 50 rows**, read each work on `https://garrulus.app/api/works/<id>` and mark the
  name `real` (the work is about that genus) or `wrong`, with one line of reason, in `eval/work/guard-sample.tsv`.
  A "the genus X" in title or abstract counts as real and as kept (the rank-word support will keep it).
- [ ] **Step 3: Report to Markus:** the two counts, real against wrong among the 50, the real ones listed. **Bar
  (Markus, 2026-12-15): more than 5 real main subjects lost among 50 means the rule is widened and measured again**
  before anything ships; how to widen is then decided with him. Write the numbers into `docs/judging.md` and commit
  (`docs: the genus guard's cost on production`).

---

### Task 13: Final scoring and documents

**Files:** `product-words-v1.txt` → `product-words-v2.txt` (and the config key), reports, `docs/false-hits.md`,
`docs/judging.md`, `docs/eval.md`, `docs/adr/0017-false-hits-rules-evidence-guard.md`, `CLAUDE.md`,
`docs/archive/specs/`, `docs/archive/plans/`.

- [ ] **Step 1: Live test, once.** `run --corpus eval/corpus/live --split test --label falsehits-final` with the new
  defaults, then `compare` against the unread baseline of Task 3 (`eval/work/live-baseline`), which now moves to
  `eval/reports`. Record the result whatever it is; **stop and report to Markus** if it is significantly worse.
- [ ] **Step 2: Add the test words to the product list** as `product-words-v2.txt`, set `"products":"product-words-v2"`,
  delete v1, run the finder-core tests. No retraining: the list is data.
- [ ] **Step 3: Check every row of `docs/false-hits.md`** with `explain --work <example work>`: record per row
  "rejected", "now <name>" or "still accepted (guard keeps it from main subjects)" in a new Status column, with the
  date; add the note on reference text converted without separators as an open defect.
- [ ] **Step 4: Write ADR-0017** (rules before the judge, evidence in it, the guard after it; why a product list is
  evidence and no stop list; the gates and their numbers), update the finder-core paragraph of `CLAUDE.md` (the new
  rules, features, `ProductWords`, the guard) and its status line, `docs/judging.md` (final table) and `docs/eval.md`
  (falsehits corpus, census and guard-cost queries). Move the spec and this plan to `docs/archive/specs` and
  `docs/archive/plans` and fix the links.
- [ ] **Step 5: Run the unit tests of every touched module** (`mvn -o -B -pl finder-api,finder-core,eval,indexer -am test`)
  and ask Markus to run `mvn -B verify` outside the sandbox. **Commit** (`docs: false hits fixed in the finder and guarded in the index (ADR-0017)`).

---

### Task 14: Rollout (Markus)

- [ ] Markus pushes and starts Jenkins with `TARGET all`. No migration. The indexer start enqueues
  `REPROCESS_NAMES {"all":true}` (new `configHash`); the guard applies as each work is re-indexed.
- [ ] When the reprocessing is through, check the rows of `docs/false-hits.md` on garrulus.app (`/api/names?q=` and
  `/api/works?name=<id>&mainSubjectOnly=true`) and fill in the "on garrulus.app" date of the Status column.
