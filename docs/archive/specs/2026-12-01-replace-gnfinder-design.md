# Replace gnfinder with our own Java name finder

> **Outcome (2026-12-06):** gnfinder is kept. Everything else built here (grammar, evidence, lexicon, judge training)
> is adopted with the judge `base-final3`; SHAPE stays off and Phase 5 is not done. See ADR-0011 and
> `docs/archive/replace-gnfinder-results.md`.

## Context

gnfinder (Go, v1.5.0) runs as a separate service that finder-core calls over HTTP. Its Bayes odds are the judge's
strongest feature (weight 17.4 in `pipeline-defaults.json`; italics 2.5, a COL binomial 1.8). The model behind those
odds is thin:
- it uses per-word features only, with no context;
- it was trained on 11k names against Project Gutenberg prose;
- it covers English and German only;
- it mostly re-encodes membership in the Global Names lists (562k genera, against COL's 439k).

Our own stages already lift gnfinder's names F1 from .66 / .74 / .50 to .88 / .95 / .79 (curated, Pensoft mode A,
Pensoft mode B; test splits). Several stages exist only to repair gnfinder's output: `EpithetGuard`, the gnfinder branch
of `AllCapsNames`, punctuation trimming, the ␤ mapping, and the subgenus gap of ADR-0003.

The remaining errors fall in three groups:
- **Uninomials.** Authors and places that are also genera ("Murina 1981", "Yunnan"), and lone genera that are missed
  ("Silene taxa", "such as Cnidaria").
- **Trinomials and infrageneric names.** Recall is .58 on Pensoft: "sect.", "ser.", "cf.", "×".
- **The PDF path.** It has no italics.

A 1:1 port of gnfinder would only reproduce its odds and its errors. The gains have to come from what it structurally
lacks:
- a grammar that knows those name forms;
- a "looks like a Latin name" score learned from COL, with real negatives (surnames, places, common words);
- evidence from the sentence and the whole document;
- one judge trained on our own gold.

**Outcome:**
- gnfinder is gone: no Go install, no service, no outage handling.
- The in-process finder is at least as accurate on every test target, and better where gnfinder's design limits us.

**Decided with Markus (2026-12-01):**
- Java, in finder-core.
- A neural model is out of this branch. It is decided later, from what is measured after the replacement.

## Status

Status: approved 2026-12-01. Branch `replace-gnfinder`. The task plan is
`docs/archive/plans/2026-12-01-replace-gnfinder.md`. Work goes phase by phase, with unit tests for every grammar rule
and an eval run at each gate.

## Design

The new parts all live in finder-core (`org.catalogueoflife.garrulus.finder.pipeline` and `.dict`).

**1. `NameGrammar`: one span walker shared by two generators.**
- It is extracted from `NameShape.follow` and `DictionaryGenerator.scan`.
- `DictionaryGenerator` keeps its dictionary start and epithet tests. Its exact-span signal stays, because
  `dictionaryVouches` and the certainty rules depend on it.
- A new **`ShapeGenerator`** (generator `SHAPE`) uses the same walker with shape tests, so it also finds words that
  COL lacks: new genera, new epithets, misspellings.
- Spans stop exactly where the dictionary walker stops today: the STOP words, act markers, and the common-word / COL
  test for a bare third word. `CandidateMerger` makes the longest span the head and absorbs everything inside it, so an
  over-long SHAPE span ("Silene taxa") would destroy the correct "Silene". This is the main risk of the whole design.
  Nested alternatives judged after the fact are out of scope.
- New grammar coverage:
  - infrageneric ranks (`sect.`, `subsect.`, `ser.`, `section`, `subg.`, `subgenus`);
  - named hybrids with `×`, which needs a tokenizer change; a hybrid formula stays two names, as in GUIDELINES §2;
  - an interposed qualifier ("Genus cf. species") goes inside the span, and `AuthorshipAttacher.qualify` already takes
    it out of the name; a leading qualifier stays outside;
  - an all-caps word whose capitalised form is a COL genus or uninomial ("CARABIDAE" in headings), since gnfinder is
    the only source of these today;
  - capitalised epithets in all-caps titles.
- The mention name is built from the verbatim, so the subgenus is kept. This follows the guidelines and closes the
  ADR-0003 gap.
- SHAPE does not run in REFERENCE blocks. They are not scored, and the scan would propose author surnames there unseen.

**2. Word model (`dict/LatinWordModel`): replaces the gnfinder odds.**
- It is a compact model over hashed character n-grams, one for the genus/uninomial slot and one for the epithet slot.
- Positives: COL genera, uninomials and epithets from an XR NameUsage stream.
- Negatives: the five common-word lists. Also capitalised negatives, which gnfinder never had:
  - surnames from `col:authorship`;
  - place names from GeoNames (CC-BY 4.0), kept only if they help on dev.
- It is built by a new `eval build-word-model` command and committed as a finder-core resource of a few MB at most,
  with a NOTICE entry.
- It is a separate file, independent of the XR release; it does not go into dictionary format v3. Reason: a v3
  dictionary would stop the indexer at start (`ColDictionaryIO:74` rejects other versions, and `BuildDictionaryHandler`
  skips files that already exist).
- Its SHA-256 goes into `configHash`.
- New features: `genusLatin` and `epithetLatin` (the minimum over epithets).

**3. Context and document evidence (`pipeline/DocumentEvidence`): what gnfinder never had.**
- Before the name:
  - an initial (a person's name);
  - a cue word: genus, family, order, "species of", "such as".
- After the name:
  - a citation, i.e. a year or "et al.". Move the CITATION pattern out of `AbbreviationExpander:56` into a shared helper.
  - a qualifier ("sp.", "spp."): `c.qualifier()` already records it.
  - a group word: taxa, species, group, clade, fungi.
- The span sits inside classification parentheses: "(Order: Family)" or "(A, B, C)".
- **Document support**, computed in two passes inside `prepare()` from raw evidence only, never from judge output:
  1. Build an index of the words that are italic or marked up on an exact span, or are dictionary binomials and their
     genera.
  2. Look each candidate up in it, excluding itself. A word that also appears in lowercase elsewhere in the document is
     a negative signal.
- `docNameDensity` counts only candidates that have independent evidence. SHAPE alone would inflate it.

**4. Pipeline changes in `PipelineNameFinder`.**
- **Certainty is rebuilt without gnfinder** (today at lines 406-433 and 612-656).
  - Full support means italic, or SHAPE on exactly the span with a word score at or above a high-precision cutoff
    chosen on dev. The cutoff is a new config key that replaces `certainOdds`.
  - SHAPE on exactly the span plus a new-name act is certain. Without this rule mode B would lose act-based certainty.
  - `gnfinderNov` is dropped; `ActTagger` covers it.
  - Measure on dev whether "≥ 2 generators" is still a meaningful test, now that SHAPE almost always co-proposes with
    DICTIONARY.
- `AbbreviationExpander:113`: a lone genus becomes an expansion source with SHAPE on exactly its span and a high word
  score.
- `EpithetGuard` is deleted. In `AllCapsNames` only the gnfinder branch of `join` goes.
- New features reach the judge in five places:
  1. a field in `CandidateFeatures`;
  2. `FeatureExtractor`;
  3. `ThresholdJudge.FEATURES` and `vector`;
  4. `NAME_GENERATOR_SET` (`ThresholdJudge:38`);
  5. start weights in `pipeline-defaults.json`.
  `JudgeTrainer` and `JudgeTuner` need no change for new features. SHAPE gets its own feature keys, because the merger
  keeps the lowest-ordinal value when keys collide.

## Phases and gates

**Gates:**
- Decide on the dev splits. Report test once per phase, with paired bootstrap 95% intervals over documents. The curated
  test has 630 names, so ±.01 F1 is about 7 names.
- **Replacement gate (my call):** on each of the three test targets, the new finder's names F1 is not significantly
  below today's .881 / .951 / .793. The interval of the difference must include or exceed 0. The mean over the three
  targets must be higher.

**Phase 0: baseline and the gap.**
- `EvalCli` (~288, ~397, ~486): `tune`, `train-judge` and `llm-judge` honour `FINDER_CONFIG` through
  `PipelineFactory.config(FinderFactory.configOverrides(...))`.
- Add paired bootstrap intervals to the reports and a compare command (two reports in, differences and intervals out).
- Measure four things:
  1. the pipeline with GNFINDER disabled and the judge retrained (gnfinder's marginal value);
  2. the candidate recall ceiling, with `{"judgeBias":50}`;
  3. the share of gold genera and uninomials on dev that are missing from the COL dictionary, after capitalising
     all-caps words;
  4. how many of those gnfinder found.
  Measure 3 decides later whether the dictionary needs more ChecklistBank sources (for example IRMNG genera); that
  would be a separate decision.

**Phase 1: `NameGrammar` and `ShapeGenerator`.**
- Grammar coverage as in Design 1.
- Replace `Generator.GNFINDER` with `SHAPE` in finder-api: the enum, `finder-api.yaml` and the fixture. Remove
  `Evidence.gnfinderOddsLog10`.
  - This is safe for the store: `mention.evidence` and `work.finder_diagnostics` are jsonb that is written but never
    read, and the full reprocess rewrites them.
  - The deploy env sets no `FINDER_CONFIG`.
- Rebuild the certainty rules, the abbreviation source, the AllCaps change and the EpithetGuard removal (Design 4).
- Retrain, then gate against Phase 0.

**Phase 2: the word model** (Design 2). Includes `build-word-model`, the resource, NOTICE and `configHash`. Retrain and
gate.

**Phase 3: context and document evidence** (Design 3). Retrain and gate.

**Phase 4: more training data.**
- A Pensoft `train` split of about 1,000+ CC-BY articles from all Pensoft journals with TaxPub, years from 2015.
  - `PensoftFetcher.candidates` gets a parameter for its year filter, and a public row builder.
  - `--exclude` takes both manifests. The curated manifest holds 32 Pensoft DOIs, 22 of them in its test split.
  - The gold is written to `eval/work` and only the manifest is committed. The gold of 300 articles is already 8 MB.
  - The eval learns a `train` split and reads the corpus kind from `GoldDocument.corpus()` instead of the directory
    name.
- A mode B subset via `fetch-pdf`, preferring articles with a PMC copy.
- Abstract-only variants of the Pensoft documents (TITLE and ABSTRACT blocks), since the live index is mostly abstracts.
- `JudgeTrainer` gets per-target example weights, so Pensoft does not swamp the curated gold.
- Retrain and gate.

**Phase 5: remove gnfinder** (only after the replacement gate passes).
- finder-core: `gnfinder/*` (client, generator, the gnfinder-only finder, exceptions), the test resources under
  `src/test/resources/gnfinder`, and `GnfinderClientIT`.
- `docker/gnfinder`.
- `docker-compose.yml`, `.env.example`, both `application.yml` files (`GNFINDER_URL`), and the `PipelineFactory`
  signature.
- indexer: `FinderConfig`; the gnfinder branch in `FindNamesHandler.guarded` and in `SampleSourceHandler`
  (`FinderUnavailableException` stays for the remote finder); `FindNamesOutageIT`.
- finder-service: `ApiErrors` and its config. Keep `maxChunkCodePoints`, which is the 413 limit.
- eval: `FinderFactory` (the `gnfinder` finder), and `ls-export` / `PreTagger` with `italics,pipeline` as the default.
- Docs:
  - `CLAUDE.md`: the gnfinder section, Commands, eval prerequisites, configuration;
  - `README.md`, `docs/design.md` (finder and known limits), `eval/GUIDELINES.md` (pre-tagging);
  - a new `docs/adr/0011-own-name-finder.md` that supersedes ADR-0003 and keeps its still-valid de-hyphenation rules;
  - `frontend/src/pages/AboutPage.tsx:39`.
- Bump `epoch` and the config. The first indexer start then runs the full `REPROCESS_NAMES` rollout, as with M7.

## Verification

- `mvn -B verify` is green at every phase: unit tests, the grammar rule tests and the ITs. After Phase 5 no IT needs
  gnfinder.
- Eval at every gate. It needs `FINDER_DICTIONARY=$PWD/eval/work/dictionary-316691.bin`, and GROBID for mode B (cached
  PDFs). Run:
  - `train-judge --corpus eval/corpus/curated --corpus eval/corpus/pensoft --mode-b --test`, then
  - `run --finder pipeline` on curated test A, Pensoft test A and Pensoft test B-doc;
  - compare with the 2026-11-29 reports, with intervals.
- The reports are committed under `eval/reports/`, and the results go in a section of the ADR.
- An end-to-end check: start the indexer locally without gnfinder, run `FIND_PENDING` on a few works, and inspect
  mentions and diagnostics. Throughput comes from `FIND_NAMES` run times in `/api/admin/status`.

## Calls I made (check these)

- Keep DICTIONARY and add SHAPE as a second generator, rather than one merged generator.
- The word model is a separate committed resource, CC-BY-SA like the common-word lists it is derived from. It does not
  go into the per-release dictionary.
- GeoNames goes in only if it helps on dev. Widening the dictionary beyond COL (IRMNG) is decided after Phase 0.
- Interposed qualifiers go inside the span, leading ones outside. This agrees with both the Pensoft gold and the
  guidelines.
- The replacement gate is defined statistically, as above.
- The `train` split's gold stays out of git.

## Outside this branch (follow-ups, not done here)

- **Deploy repo** (`~/code/col/deploy/garrulus`): remove `col-garrulus-gnfinder.service`, its `After`/`Wants` in
  `col-garrulus-indexer.service`, `GNFINDER_URL` in `garrulus.env`, and the gnfinder steps in `README.md`. To be done
  with Markus at deploy time.
- **Backfill timing:** deploying the new finder reprocesses every named work. Ideally the full 2000-to-now backfill
  starts after this lands, otherwise those roughly 5M works are named twice. The pilot backfill is unaffected.
- **Later:** a neural model, measured on whatever errors are left after Phase 5.
