# False hits: finder rules, judge evidence and a main-subject guard — design

Status: approved by Markus 2026-12-15 (approach C, the design and the guard's bar of 5 in 50, in conversation).

## Why

`docs/false-hits.md` lists wrong names https://garrulus.app finds and shows: product and database names that are COL
genera (Multiplex, Scopus, Xenium), a genus plus an ordinary word read as a species ("Scopus data", "Fraxinus showing"),
abbreviations expanded to the wrong genus ("Scopus aureus"), an author's surname read as a genus (Sousa) and an all-caps
gene family read as a genus (OSCA as *Osca*). Several are main subjects and so reach the front page, feeds and alerts.

Markus's aim (2026-12-15): the finder should not find these names at all; most important, they must not reach readers.

## What the cases show

Reproduced on 2026-12-15 with the pipeline defaults, gnfinder v1.5.0 and a dictionary rebuilt from COL26.11 XR (key
317037; the 316691 file is lost). The scores match production's decisions.

| Case | Path | What carried it |
|---|---|---|
| Multiplex (title, work 2221327) | judged, 0.53 | `blockType.TITLE` +1.49; gnfinder odds only 0.2 |
| Xenium (2221298) | judged, 0.81 | gnfinder odds 4.7 (+3.0) |
| Scopus (2112277, 291313) | judged, 0.66 to 0.87 | gnfinder odds 4.7; "PubMed, Scopus, and Web of Science", "the Scopus database" |
| Scopus data, Scopus records | judged, 0.95 to 0.97 | gnfinder odds 4.5 to 7.2; "data" and "records" are COL epithets (`dictHit.EPITHET`) |
| Multiplex serum (136395) | judged, 0.58 | gnfinder odds 2.8; "serum" is a COL epithet |
| Fraxinus showing (2221303) | judged, 0.82 | gnfinder odds 3.9. The genus *Fraxinus* is real; only the span is wrong |
| OSCA (title, 2522165) | judged, 0.92 | "family" after it counts as a rank word (`groupWordFollows` +2.04), TITLE +1.49 |
| OSCA gene (164268, 2522165) | judged, 0.76 to 0.91 | `groupWordFollows` ("family" follows), gnfinder odds 2.8 |
| Sousa (100843) | judged, 0.71 | `docNameDensity` +2.55 in a name-dense abstract; "…annonae Sousa, Lofego, and Gondim Jr." is no citation for `Citations` |
| S. cerevisiae → Sousa cerevisiae (2349222, references) | **certain** | the name is right, the expansion wrong: its source, a lone "Sousa" in the reference list, is one the judge rejects |
| S. doi → Sousa doi (synthetic reference "293S–301S. doi: 10.…") | judged, 0.81 | the dictionary alone reads "S. doi" as an abbreviation with the COL epithet "doi" |
| S. chinensis → Scopus chinensis (synthetic, next to *Scopus umbretta* and a lone *Sousa*) | certain | the expander prefers any binomial's genus over a lone genus, although COL knows *Sousa chinensis* and no *Scopus chinensis* |

Not reproduced: "Sousa da" (its text is not public; the synthetic sentence is rejected) and
"Sousaampereiramopseudomonas aeruginosa" (reference text converted without separators).

Three facts follow. Every false name but the expansions is **judged**, so evidence can reach it. Expansion happens before
judging and ignores both COL and the judge. And the judge has no feature for capitals, for what kind of word follows, or
for the company a word keeps in a list; `blockType.REFERENCE` has weight 0, more lenient than a paragraph (-0.65),
because no gold holds references.

## Goals, non-goals, anti-goals

**Goals**

1. Every reproducible case of `docs/false-hits.md` is no longer accepted on its example work, and "Fraxinus showing"
   becomes *Fraxinus*.
2. Names F1 is not significantly worse on any test target (curated, Pensoft mode A and B, live), by `eval compare`.
3. A genus that nothing in the work supports is never a main subject, whatever the judge says.
4. The cases stay measured: a regression corpus built from them is part of training and of every later evaluation.

**Non-goals**

- An LLM judge (decided against in `docs/judging.md`).
- Title case ("Peganum Harmala").
- The COL-tree outlier check of issue #1 (a lone name whose branch splits from every main subject). It can follow later.
- Reference text converted without separators ("SousaAMPereiraMOPseudomonas aeruginosa", "interfacEBMC Res.
  Notes2012…"). It is a converter defect with its own scope; it gets a note in `docs/false-hits.md`.

**Anti-goals**

- A stop list. *Scopus umbretta*, *Sousa chinensis* and a lone *Sousa* in a dolphin paper must stay. Every word list
  here feeds a judge feature with a trained weight, or a rule that COL can overrule.
- Weights or rules fitted to the 20 listed rows only. What is trained must also hold on words it has not seen.
- Losing new species. A name COL cannot know yet must survive every new rule.

## Constraints

- Any change to rules, features or weights changes the finder `configHash`: the first indexer start after the deploy
  re-finds all named works (`REPROCESS_NAMES {"all":true}`, about 1.7 million). Everything ships as **one rollout**.
- The judge is trained on dev splits only; test splits are scored, never trained on. The live test split has been scored
  by seven variants already: it is scored once here, at the end.
- No paid service. Every name points at an exact span. The `NameFinder` contract (`finder-api`) stays compatible.
- The sandbox of the coding session cannot write `~/.m2`: `mvn install` and `exec:java` fail there. The eval CLI runs
  from the module jars (`mvn -o -DskipTests -pl eval -am package`, then `java -cp …`) with
  `-Djava.io.tmpdir=$TMPDIR`; gnfinder needs a writable `HOME` for its log.
- The eval dictionary is now `eval/work/dictionary-317037.bin`. The committed reports used 316691, so the baseline is
  run again on 317037 before anything changes, and all comparisons use that baseline.

## Approaches

- **A, finder only.** Rules where the judge has no say, new judge evidence for the rest. Fixes the source. A lone
  "Scopus" or "Xenium" in a methods sentence has little local evidence, so some homonyms survive.
- **B, reader-side guard only.** After matching, a genus nothing in the work supports is never a main subject. Needs
  only a rescore and catches homonyms nobody listed, but the names stay in the index and on their name pages.
- **C, both, finder first (chosen by Markus).** A as one rollout plus a small B. A removes four of five patterns at the
  source; B covers the homonyms, where the finder's evidence is weakest and readers are hit hardest (14 of 16 Multiplex
  works have it as a main subject).

## Design

### 1. Tools and data (first, before any finder change)

1. **`eval explain`.** `explain --work <garrulus work id> | --corpus <dir> --doc <docId> [--match <regex>]` prints each
   candidate with its block type, verbatim, name, kind, certain or judged, the judge score, gnfinder odds and every
   non-zero feature with its weight and contribution. A work is read from the public API: its typed full-text blocks
   when the API returns them (`text`), else title and abstract through `LiveDocuments`. It replaces the scratch probe
   this design was researched with.
2. **Regression corpus `eval/corpus/falsehits`.** Same format as `eval/corpus/live` (manifest and `gold.jsonl.gz`,
   scored like the curated set, docId `garrulus:<work id>`):
   - **Cases:** the example works of `docs/false-hits.md` and two to three more works per wrong name, taken from
     `/api/works?name=<id>`.
   - **Counter-examples:** works where the same words are right (*Scopus umbretta* with a lone *Scopus*; *Sousa
     chinensis* and lone *Sousa* in cetacean papers) and works where a real genus stands before a method word or in
     capitals ("Arabidopsis genome", "Drosophila data", a title in capitals).
   - **Excerpts, not whole full texts** (my call, to keep the checking small): a full-text work enters as its title,
     abstract, the paragraphs and captions that hold the case, and up to 30 entries of its reference list, built like
     the excerpts of `curated-add-acts`. Only works whose text the API returns under an open licence. Every block of a
     document is annotated and scored (no excluded blocks), so reference blocks get gold for the first time.
   - **Gold:** a draft from production's mentions minus the wrong names, as Label Studio tasks like the live set;
     Markus checks names and main subjects. The draft is never used as gold unchecked.
   - **Split by word:** all documents of one wrong word go to the same split, and every pattern has words in both
     splits, so each feature fires in training and the test split holds words the training never saw. Proposed dev:
     Scopus, Multiplex, OSCA, Sousa. Proposed test: Xenium and, from the census, at least one more product, one gene
     family and one surname. The other census words are divided between the splits.
   - **Limit, accepted:** reference blocks are learned from works chosen for their false hits, and no other corpus has
     reference gold, so recall inside reference lists is not measured anywhere. Names found only in references are never
     main subjects.
3. **Homonym census.** Five listed words are too few to learn from or to test on. A read-only query on production
   (written here, run by Markus) lists genus-rank uninomials by number of works, with the share of those works that hold
   no species of that genus and no italic mention of it. The top of that list is read by hand; the homonyms found
   (expected: more platforms, databases, software and gene families) each give two works to the corpus and an entry to
   the product list of section 3.
4. **Baseline.** Production's config on curated, Pensoft A and B (dev and test) and falsehits (dev and test) with
   dictionary 317037. Pensoft test A is done: names F1 .958 (P .963, R .954), the same as on 316691. The live test
   baseline is run now too, because only now is the code production's finder, but its report stays unread until the
   end, when the new finder is scored on live test once and the two are compared.

### 2. Rules (no training)

1. **Species epithet.** Outside italics and publisher markup, a first epithet that is a common word of the document's
   language (`CommonWords`, English when unknown) or one of the method words of section 3 ends the name before it,
   unless COL knows the genus–epithet pair (`ColDictionary.isBinomial`) or a new-name act marker follows the span.
   - It is one rule of the shared grammar, so the dictionary generator, SHAPE and the `EpithetGuard` (for gnfinder's
     spans) apply it alike.
   - "Scopus data", "Multiplex serum" and "Fraxinus showing" become the lone genus, which is then judged as a
     uninomial: *Fraxinus* stays, Scopus meets the evidence of section 3.
   - An abbreviation left without an epithet is dropped, as today ("S. doi" once "doi" is a method word).
   - **New species.** The common-word list holds real epithets (minor, major, alba, marina, nova), and a species COL
     does not have yet is printed without italics in most abstracts and in GROBID text. So the pair is also kept when
     the same pair is italic, publisher-tagged or followed by a new-name act anywhere else in the document.
   - **Gate (my call):** before the rule is adopted, count on every gold set (curated, live, Pensoft and Pensoft train,
     mode B and abstract-only variants included, where nothing is italic) the gold names it cuts against the false
     names it removes. The counts go into `docs/judging.md`; if it cuts more gold names than it removes false ones on
     any target, the common-word half is narrowed to a shorter list before going on.
2. **Abbreviation after a digit.** An abbreviated genus never starts right after a digit or a letter ("293S–301S.").
3. **Name particles.** The lower-case particles of an author name (those of `AuthorshipAttacher`: de, van, von, der,
   den, di, da, du, le, la, del, zu, ter) are never an epithet ("Sousa da Silva").
4. **Abbreviation expansion** (`AbbreviationExpander`):
   - A lone genus is a source only if COL knows the pair with the abbreviation's epithet, or a new-name act marker
     follows the abbreviation, or the lone genus is italic or publisher-tagged.
   - Among the matching genera of any tier, one whose pair COL knows wins over those whose pair it does not ("S.
     chinensis" takes *Sousa* next to *Scopus umbretta*). Today COL breaks a tie only inside one block.
   - After judging, an expansion whose source the judge rejected is undone: the mention keeps its abbreviated name and
     carries no `expandedFrom` hint. This needs the source's outcome in `finish`, where the span lookup exists already.

### 3. Judge evidence (trained)

New features of `ThresholdJudge`; names are proposals:

| Feature | Fires when | Aimed at |
|---|---|---|
| `capsInMixedCase` | the first word has two or more letters and no lower-case one, and less than half of the block's words are all-caps; never for a case copy of `AllCapsNames` | OSCA |
| `symbolNearby` | the document holds a token built on that all-caps word with a short prefix or a number (BpOSCA1.2, CsOSCA, OSCA1) | OSCA |
| `termWordFollows` | the word right after the span is a method, product, data or gene word (PCR, assay, panel, platform, database, data, records, sequencing, gene, genes, protein, …) | Multiplex PCR, Scopus database, OSCA genes |
| `listedWithNonNames` | a one-word span is an item of an enumeration (commas, "and", "or") and a neighbouring item starts with a capitalised word that no generator proposed and COL does not know | "PubMed, Scopus, and Web of Science"; "Sousa, Lofego, and Gondim Jr." |
| `listedWithNames` | the same, but the neighbouring item is a candidate or a COL name. Needed because a genus cut out of a false pair loses gnfinder's odds, which belonged to the pair | "Borago, Crataegus, and Fraxinus" |
| `authorPosition` | a one-word span stands right after a multi-word candidate, or after a lower-case word that follows a capitalised one | "Daidalotarsonemus annonae Sousa" |
| `product` | the span's first word is in the product list | Scopus, Xenium, Multiplex |

- **Product list.** A reviewed text file in the repository, loaded as a resource of its own (not inside the binary
  lexicon, so the surname and place lists need no rebuild): product, database, platform, software and gene-family names
  that are also COL genera, from the listed cases and the census. Unlike the lexicon's lists it holds COL genera on
  purpose, which is safe because it only feeds a feature: a species of the genus elsewhere in the document
  (`docSupport`), a rank word or italics outweigh it. A changed list gets a new name, which changes the `configHash`.
- **"family" after an acronym.** `groupWordFollows` helped OSCA. It is left as it is; `capsInMixedCase` has to outweigh
  it, and the corpus has the examples to learn that from.
- **`blockType.REFERENCE`** is trained for the first time, on the reference blocks of the regression corpus.
- **Training.** As base-final3, pooled, plus the new corpus:
  `train-judge --corpus curated --corpus pensoft --corpus live --corpus falsehits --mode-b`. If a dev case is still
  accepted because 30 documents drown among 73,000 candidates, the falsehits corpus gets a weight (a new option beside
  `--balance`); both fits are reported. No weight is set by hand.
- **The product list and the test split.** Words of the test split stay out of the product list until the final
  scoring, so the test measures the context features on unseen words. They are added afterwards; the list is data, no
  weight depends on it.
- A feature without measurable effect is dropped, unless it is the only evidence against a listed case.

### 4. Main-subject guard (indexer)

A name of kind UNINOMIAL and rank genus (the parsed rank) is a main subject only if the work
supports the genus by one of:

- another name of the work outside the references is a species or infrageneric name of that genus (expanded
  abbreviations count);
- one of its mentions outside the references was found in italics or publisher markup (the mention's stored generators);
- one of its mentions carries an act;
- a rank word names it ("the genus Sousa"), which the finder passes on as a new mention hint.

Otherwise its salience is stored as today, `main_subject` is false, and it gives the work no code or taxgroup.

- The rule lives beside `Salience` in `finder-core`, so `WorkIndexer.aggregate` (indexing and `RESCORE_SALIENCE`) and
  the eval share it.
- A switch `garrulus.salience.genus-guard` (default on), listed in the README's configuration table.
- **Its cost is measured before it is switched on.** The gold cannot say: live's main subjects are unchecked, curated
  has 21. So a second read-only production query (run by Markus) counts the genus main subjects the guard would demote
  and draws 50 of them at random; each is read on garrulus.app and marked real or wrong. The bar (Markus, 2026-12-15): if more than 5
  of the 50 are real main subjects, the rule is widened (for example by a judge score close to 1) and measured again.
  The numbers go to Markus before the rollout.

### 5. Rollout

- One deploy of indexer and `web` (`TARGET all`, started by Markus). No migration is expected; the new hint travels in
  the mention's stored evidence. The builder confirms that before the plan is final.
- The indexer start re-finds all works at `REPROCESS` priority; the guard takes effect work by work as they are
  re-indexed.
- Afterwards each row of `docs/false-hits.md` is checked on garrulus.app and the file gets a status column.

### 6. Acceptance

Blocking the rollout:

1. falsehits **dev** split: no listed wrong name accepted; every counter-example name kept, dev and test.
2. Guard: no listed wrong name is a main subject in the falsehits corpus, dev and test; its cost is within the bar of
   section 4.
3. curated test, Pensoft test A and B: `eval compare` against the 317037 baseline shows no target significantly worse.
4. Live test, scored once at the end against the unread baseline: not significantly worse.
5. Unit tests hold the literal sentences of the table above for each rule and feature.

Reported, not blocking (my call, from Markus's priority that readers come first): the wrong names still accepted on
the falsehits **test** split. A lone homonym the finder has never seen has little local evidence; the guard is what
keeps it from readers. The count goes into `docs/judging.md` and `docs/false-hits.md`.

### 7. Documents

`docs/false-hits.md` (status per case, the converter note), `docs/judging.md` (features, results), `docs/eval.md`
(`explain`, the falsehits corpus, the census, running without `mvn install`), `docs/indexing.md` (the guard),
`docs/adr/0017` (rules before the judge, evidence in it, the guard after it), the finder-core paragraph of `CLAUDE.md`,
`finder-api.yaml` (the new hint), `README.md` (the guard's switch).

## Left to the builder

Feature and option names, the word lists' exact content, the regular expressions, the all-caps share, how the falsehits
corpus is weighted, the census query, and the order of the commits within the one rollout.

## Open for Markus

1. Running the two read-only production queries (census, guard cost) and checking the draft gold (about 40 to 60
   short documents) are his time.
2. The guard's cost numbers, once measured, before the rollout.
