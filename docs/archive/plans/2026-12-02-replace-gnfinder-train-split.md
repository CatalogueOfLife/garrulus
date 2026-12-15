# Replace gnfinder: a training split (Phase 4) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps
> use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Train the SHAPE judge on more than the 226 dev documents, so that its 44 features generalise. Then decide the
replacement gate again.

**Situation:** evidence-p9 is level with today's production on every test target, but the test mean is .0005 lower
(`docs/archive/replace-gnfinder-results.md`). By the evidence plan's Task 4, more training data comes before the character
model.

**Architecture:**
- A Pensoft `train` split of CC-BY articles disjoint from the existing corpora, fetched with the existing
  `PensoftFetcher` and kept in `eval/work`. Only its manifest is committed.
- `train-judge` trains on dev and train together (`--split dev,train`).
- Abstract-only variants of the Pensoft documents (TITLE and ABSTRACT blocks) as further training targets, because the
  live index is mostly abstracts.
- No mode B for the train split: GROBID and PDFs are not available here.

**Spec:** `docs/archive/specs/2026-12-01-replace-gnfinder-design.md`, Phase 4.

## Global Constraints

- The constraints of the previous plans hold.
- Test splits stay untouched: never train on them, and no test DOI appears in the train split.
- Pensoft: 1 request per second (the fetcher's own pacing); the User-Agent of the fetcher.

## Review Focus

1. **No leak into test.**
   - No train DOI may be in `eval/corpus/pensoft/manifest.tsv`, whose test split holds 200 documents.
   - No train DOI may be in `eval/corpus/curated/manifest.tsv`, which holds 32 Pensoft DOIs.
   - Pinned in Task 1.
2. **Excluded blocks follow the document's corpus, not the directory name.** A train corpus in `eval/work/pensoft-train`
   must get the Pensoft rules (REFERENCE excluded) and its Pensoft mode B handling. Pinned in Task 1.
3. **Abstract-only variants keep exactly the TITLE and ABSTRACT gold.** Their spans and offsets must stay valid. Pinned in
   Task 2.

### Task 1: The train split

**Files:**
- Modify: `EV/corpus/PensoftFetcher.java`.
  - `candidates(long seed, String fromDate)`; the old `candidates(seed)` uses 2024-01-01.
  - `static Set<String> manifestDois(Path manifest)`: every cell starting with `10.`, lower case, of any TSV.
- Modify: `EV/EvalCli.java`.
  - FetchPensoft:
    - `--split <name>` gives every row that split instead of dev/test;
    - `--from-date`;
    - `--exclude <manifest>` (repeatable) skips their DOIs.
  - `checkSplit` accepts `train`.
  - `readSplit` takes a comma-separated list of splits.
  - TrainJudge and Tune accept `dev`, `train` or `dev,train`, never test.
  - The Pensoft rules apply to a document whose `GoldDocument.corpus()` is `pensoft`, not to a directory named so.
- Test: `ET/corpus/PensoftFetcherTest.java`, `ET/EvalCliRunTest.java`.

- [ ] **Step 1: Write the failing tests.**
  - `manifestDois` reads both manifest formats (Pensoft: column doi; curated: column doi among nine).
  - Excluded DOIs are skipped by the sampling helper.
  - `--split train` labels all rows train.
  - `EvalCli.splits("dev,train")` gives both.
  - `EvalCli.isPensoft(goldDocs)` is true for documents of corpus pensoft whatever the directory.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests again; expect PASS.** The eval module verify is green.
- [ ] **Step 5: Commit.** `feat(eval): a Pensoft train split disjoint from the eval corpora`

### Task 2: Abstract-only training targets

**Files:**
- Create: `EV/corpus/AbstractOnly.java`, with `static GoldDocument of(GoldDocument g)`.
  - It keeps the blocks of type TITLE and ABSTRACT, and the names, acts and contexts in them.
  - The docId gets the suffix `#abs`; the split is unchanged.
- Modify: `EV/EvalCli.java`. TrainJudge `--abstracts` adds, for each Pensoft mode A target, a target
  `<label>-abs` of the abstract-only documents.
- Test: `ET/corpus/AbstractOnlyTest.java`.

- [ ] **Step 1: Write the failing test.** A document with TITLE, ABSTRACT, PARAGRAPH and REFERENCE blocks, with names in
  each. The result has the first two blocks and their names, with offsets unchanged.
- [ ] **Step 2: Run it and see it fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the test again; expect PASS.**
- [ ] **Step 5: Commit.** `feat(eval): abstract-only training targets for train-judge`

### Task 3: Fetch, train, measure

- [ ] **Step 1: Fetch.** About 600 CC-BY Pensoft articles from 2018 onward into `eval/work/pensoft-train`, excluding both
  manifests. The run needs a relay started in the same command, with `*.pensoft.net` declared. Then copy the manifest to
  `eval/corpus/pensoft-train-manifest.tsv`, committed.
- [ ] **Step 2: Train evidence-p10** on `--split dev,train` with all three corpora plus `--abstracts`, and run the six
  reports.
- [ ] **Step 3: Compare** with base, base-g and evidence-p9.
- [ ] **Step 4: Write the results section, and decide the replacement gate.**
- [ ] **Step 5: Commit.**
