# M7 judging: the trained judge and a local LLM judge (2026-11-29)

M7 replaces the hand-tuned weights of the pipeline judge by trained ones and measures whether a local LLM, deciding
the candidates the judge is unsure of, adds anything. No paid service is used (decided 2026-11-29): the LLM runs in
Ollama on the laptop.

False hits seen in production (Multiplex, Scopus, Xenium, ...) are collected in `docs/false-hits.md` for the
next step.

## The trained judge

The judge stays the same model in production: `ThresholdJudge`, `logistic(bias + Σ w·x) >= threshold` over the
features of `ThresholdJudge.FEATURES`. Only its numbers change, in
`finder-core/src/main/resources/org/catalogueoflife/garrulus/finder/pipeline/pipeline-defaults.json`.

`eval train-judge` (`JudgeTrainer`) fits them:

- **Examples:** the candidates the judge decides on (not certain), outside each target's excluded blocks, labelled the
  way the scorer counts (an exact gold span in mode A, a gold name of the document in mode B).
- **Data:** the dev splits only: curated (31 documents), Pensoft mode A (100) and Pensoft mode B (the GROBID TEI of the
  same PDFs, no italics; from the PDF cache). 72,083 judged candidates, 22,877 of them gold.
- **Fit:** L2-regularised logistic regression by Newton's method, every weight and the bias. `lambda` by 5-fold
  cross-validation over documents (chosen: 0.1), the threshold by the mean names F1 over the three targets (0.45).
- **Unseen features keep their hand-set weight.** TaxPub taxon-name markup is stripped from the eval corpora (it is
  where the Pensoft gold comes from), so a fit would give `taxonMarkup` 0. It keeps 8.0.

```
export FINDER_DICTIONARY=$PWD/eval/work/dictionary-316691.bin   # and gnfinder on 8778, GROBID for mode B
mvn -q -pl eval exec:java -Dexec.args="train-judge --corpus eval/corpus/curated --corpus eval/corpus/pensoft --mode-b --test"
```

### Results (test splits, never trained on)

Names F1, STRICT, both judges on the same documents. Six curated abstracts are left out of every run since 2026-11-29:
OpenAlex changed their text after they were annotated, so their spans no longer fit (the eval now warns and skips
them). The curated numbers are therefore not comparable with the 2026-11-19 reports.

| Target | Hand-tuned P / R / F1 | Trained P / R / F1 |
|---|---|---|
| curated test (74 documents) | .863 / .881 / **.872** | .885 / .878 / **.881** |
| Pensoft test, mode A (200) | .923 / .948 / **.935** | .956 / .946 / **.951** |
| Pensoft test, mode B (196 with a cached PDF) | .781 / .790 / **.785** | .802 / .784 / **.793** |

The trained judge mainly removes false positives (Pensoft mode A: 3,094 to 1,708) and keeps the recall. Acts,
contexts and authorship are unchanged (curated test: acts .681, contexts .441, authorship .590 with both judges).
Reports: `eval/reports/2026-11-29-pipeline-{curated,pensoft}-{dev,test}-A-STRICT.*`.

**New feature `placeWordFollows`** (issue #1): the word after the span is a place word ("Pushta settlement",
"Temnikovsky District"). It is learned clearly negative (-3.6) and lowers the cross-validated log loss, but the gold
has too few place names to move F1 (dev mean .9125 with and without it, test .8753 without, .8749 with). It is kept,
since it targets a real error class of the live index.

**Deploying changes the finder.** The weights are part of the finder `configHash`, so the first indexer start after
the deploy enqueues `REPROCESS_NAMES {"all":true}` (`garrulus.finder.rollout-on-start`). Every named work is found again
with the trained judge.

## Features for the false hits

Seven features of `ThresholdJudge.FEATURES` follow `exampleCueBefore`, for the wrong names of `docs/false-hits.md`
(design: `docs/superpowers/specs/2026-12-15-false-hits-design.md`, section 3). The vector holds all seven; a feature
whose weight is not in `pipeline-defaults.json` counts 0, so they change no score until a training gives them one.
Booleans, 1 or 0:

- `capsInMixedCase`: the span's first word has two or more letters and no lower-case one, and fewer than half of the
  words of two letters or more in its block are in capitals ("the OSCA family"; not a title in capitals, which
  `AllCapsNames` handles).
- `symbolNearby`: the first word is in capitals with three or more letters, and the document holds a token built on it
  with a prefix of one to four letters with a lower-case one and/or a suffix that starts with a digit ("BpOSCA1.2",
  "CsOSCA", "OSCA1"; not "COSCA", not "OSCA-like"). Punctuation at the ends of a token does not count.
- `termWordFollows`: the word right after the span, after whitespace only, is a method or data word of `TermWords`
  ("Multiplex PCR", "Scopus database", "OSCA genes").
- `listedWithNonNames`: a one-word span is an item of an enumeration (`Enumerations`), and the item before or after it
  is a non-name item: none of its capitalised words starts a candidate or is a COL genus or uninomial ("PubMed, Scopus,
  and Web of Science").
- `listedWithNames`: the same, but the item is a name item: one of its capitalised words starts a candidate or is a COL
  genus or uninomial ("Borago, Crataegus, and Fraxinus"; "Ecology of Carabus, Pterostichus" in a title). It keeps the
  weight of the first from punishing a genus cut out of a false pair. Both may hold, one for each side.
- `authorPosition`: a one-word span starts, after whitespace only, where a candidate of more than one word ends
  ("Daidalotarsonemus annonae Sousa").
- `product`: the span's first word, unless it is an abbreviation, is in the reviewed list of product, database and
  gene-family names that are also COL genera, case ignored ("Scopus", "Scopus umbretta", "OSCA"; not "S. umbretta"). It
  is evidence, not a block: the weight comes from the training. The list is the resource
  `finder-core/src/main/resources/org/catalogueoflife/garrulus/finder/dict/product-words-v1.txt` (`ProductWords`): one
  word per line, a trailing `#` comment says what it is. Its first 12 words come from the production cases of
  `docs/false-hits.md` and the homonym census; it holds no word of the falsehits test split. To grow it, copy it to
  `product-words-v2.txt`, add the words and set the pipeline config key `products` to `product-words-v2`: the changed
  list has a new name and so a new `configHash`. A feature weight still counts 0 until a training gives it one.

Enumerations: items are separated by ",", ", and", ", or", "and", "or" or "&"; an item starts with a capitalised word.
The item after is its first word, right after the separator. The item before is walked back from the separator, past
closed parentheticals at its end ("Carabus (Fabricius), Pterostichus"): capitalised words ("Gondim Jr."), the
connector "of" between them ("Web of Science", "Ecology of Carabus") and at most two lower-case epithets at its end
("Aus bus"). Any other lower-case word, a word ending in a comma, colon, semicolon or a dot that is no initial's, and an
opening bracket end it, so "We searched PubMed, Scopus" gives PubMed. A common word that starts the sentence is no part
of the item: "However, Carabus" gives no item, "The Web of Science, Scopus" the item Web of Science.

The mention hint `rankWord` (`"true"`) marks a name whose `rankWordAgrees` holds ("the genus Sousa").

## A local LLM on the gray zone

`eval llm-judge` (`LlmJudgeEval`) lets an Ollama model decide the candidates the trained judge scores between 0.2 and
0.8; everything else keeps the trained decision, and certain names stay accepted. The model sees about 60 words on
either side with the candidate marked `[[…]]`, and answers JSON `{"name": true|false}` (temperature 0). It may only
accept or reject the span; it never adds a name. Answers are cached per model in `eval/work/llm/`.

```
mvn -q -pl eval exec:java -Dexec.args="llm-judge --corpus eval/corpus/curated --corpus eval/corpus/pensoft --overrides-file <train-judge overrides> --model qwen3.5:9b"
```

Names F1 on the test splits (mode A; the gray zone held 75 curated and 2,660 Pensoft candidates), measured with the first
trained judge (before `placeWordFollows`; its test F1 differs from the final one by at most .001). Time per candidate on
the laptop (Apple M4 Pro, 48 GB, Metal GPU), Pensoft test:

| Judge | curated test | Pensoft test | s per candidate |
|---|---|---|---|
| trained alone | .882 | .951 | – |
| + `qwen3:30b-a3b` | .896 | .957 | 0.35 |
| + `qwen3.5:9b` | .899 | .959 | 0.51 |
| + `qwen3:8b` | .899 | .957 | 0.54 |
| + `qwen2.5:32b-instruct` | .901 | .959 | 2.6 |

Every model helps a little: about +1.5 points on the curated gold, +0.6 to +0.8 on Pensoft. The small new `qwen3.5:9b`
is as good as the 32B model at a fifth of its time; `qwen3:30b-a3b` is the fastest.

**Not measured:** mode B (the TEI path, where the trained judge is weakest) and the speed on the CPU-only GBIF VM, which
will be several times slower than the laptop's GPU.

## Recommendation

1. **Deploy the trained judge** (done in `pipeline-defaults.json`). It is better on every test target and costs nothing.
2. **Keep the LLM judge off for now.** Its gain is real but small, and a full reprocessing or the backfill would need
   hundreds of thousands of calls. Worth it for the live harvest only, and only if the VM answers fast enough: measure
   `qwen3.5:9b` and `qwen3:30b-a3b` on the VM first. The production judge (`llmJudgeEnabled`) is not built yet.
3. **Next judge features** come from the work trees (issues #1 and #2): a lone uninomial whose COL branch splits from
   every main subject at kingdom or phylum, a capitalised word before "settlement", "district", "province". They need a
   feature in the finder or a check after matching, then a retrain.

## Benchmark on the VM

`eval llm-judge --corpus eval/corpus/pensoft --splits test --model <m> --export <file>` writes the gray zone of the
Pensoft test split (CC-BY articles only) with the laptop's answers as JSON lines. `eval/scripts/llm-bench.py` replays it
against any Ollama server (Python standard library only) and prints seconds per candidate, agreement with the laptop
and correctness against the gold. Exported 2026-11-29 for the final trained judge (2,634 prompts each):
`eval/work/llm/bench-pensoft-test-qwen3.5_9b.jsonl` and `bench-pensoft-test-qwen3_30b-a3b.jsonl` (not committed;
copy them over). On the laptop `qwen3.5:9b` takes 0.24 s per candidate (median); with it the trained judge's Pensoft
test F1 goes from .951 to .958.

On the VM (Ollama bound to 127.0.0.1, `OLLAMA_NUM_PARALLEL=1`):

```
ollama pull qwen3.5:9b && ollama pull qwen3:30b-a3b          # 7.6 and 18.6 GB
python3 llm-bench.py bench-pensoft-test-qwen3.5_9b.jsonl --limit 300 --threads <half the cores>
python3 llm-bench.py bench-pensoft-test-qwen3_30b-a3b.jsonl --limit 300 --threads <half the cores>
```

The live harvest needs roughly 500 to 2,000 calls a day; the script prints the minutes 1,000 candidates take there.

### Result on the GBIF VM (2026-11-29)

The VM has 8 cores (AVX2, no AVX-512), 31 GB RAM, no swap. `qwen3.5:9b`, Ollama CPU-only, 4 threads, 100 candidates:
**14.1 s per candidate (median), 24.7 s at the 90th percentile**, mean 12.4 s; 241 prompt tokens, 6 answer tokens; the
answers agree 100% with the laptop's. 1,000 candidates take about 3.4 hours of half the VM, for about +0.7 points of
Pensoft F1. `qwen3:30b-a3b` (about 20 GB loaded) does not fit next to the stack without swap.

**Decision: the production LLM judge is not built.** The trained judge carries the M7 gain at no cost. Revisit with a
GPU, a much faster small model (measure its quality on the gold first), or a gold set where the LLM gains clearly more.

## False hits (2026-12)

The baselines before any change for the false hits (`docs/false-hits.md`). Production's finder (config
`cea3e8b1`, the trained judge `base-final3`) on the new COL dictionary 317037, `run --finder pipeline --match STRICT
--label base317037`. Dictionary 316691, which the earlier numbers used, is lost. 317037 gives the same Pensoft test
mode A score as `base-final3` on 316691 (.958), so the dictionary swap alone moves nothing there. Later steps of this
work are compared with these rows (`compare --base <report.json> --new <report.json>`).

Names, STRICT. Mode B is the cached PDF path (`--cache-only`, GROBID's TEI from the cache, scored per document).

| Corpus | Split | Mode | Documents | P | R | F1 | tp | fp | fn |
|---|---|---|---|---|---|---|---|---|---|
| Curated | dev | A | 30 | .990 | .927 | .957 | 191 | 2 | 15 |
| Curated | test | A | 80 | .978 | .899 | .937 | 629 | 14 | 71 |
| Pensoft | dev | A | 100 | .960 | .958 | .959 | 25,964 | 1,075 | 1,152 |
| Pensoft | test | A | 200 | .963 | .954 | .958 | 37,375 | 1,420 | 1,820 |
| Pensoft | dev | B | 97 | .863 | .863 | .863 | 6,666 | 1,062 | 1,057 |
| Pensoft | test | B | 196 | .810 | .796 | .803 | 8,898 | 2,090 | 2,282 |

Mode B scores the documents with a cached PDF: 3 of the 100 dev and 4 of the 200 test documents have none and are
skipped. The curated dev split has 31 documents, one fewer is scored: OpenAlex has changed the abstract of
`openalex:W4413897306` since its annotation (the text's SHA-256 no longer fits), so the eval leaves it out. The curated
test split scores all 80.

Reports: `eval/reports/2026-12-15-pipeline-base317037-{curated,pensoft}-{dev,test}-{A-STRICT,B-STRICT-doc}.*`.

The falsehits baseline follows once its gold exists (`eval/corpus/falsehits` has none yet); it will be run from the same
jar snapshot (production's finder, before the changes).

### Species-epithet rule (Task 4)

Gate of the rule (`docs/indexing.md`, "Species-epithet rule"): the same jar run with `speciesEpithetRule` off and on,
dictionary 317037, gnfinder v1.5.0. Binomial row of the reports (`kind:BINOMIAL`), STRICT; mode B is `--cache-only`, per
document. With the rule off every names score equals the baseline above.

| Target | fp off | fn off | fp on | fn on |
|---|---:|---:|---:|---:|
| Curated dev A | 0 | 1 | 0 | 1 |
| Pensoft dev A | 497 | 66 | 479 | 66 |
| Pensoft dev B | 435 | 309 | 394 | 310 |

The rule removes 18 and 41 false binomials ("Raphia palms", "Elasmopus found", "Nasus obvious") and adds one false
negative, in mode B only. All names, rule on: Pensoft dev A tp 26,007, fp 1,061, fn 1,109 (off: 25,964, 1,075, 1,152);
Pensoft dev B tp 6,667, fp 1,023, fn 1,056 (off: 6,666, 1,062, 1,057); curated dev unchanged. Keeping a new name with an
authorship before its marker ("Xus alba Smith, sp. nov.") changes none of these counts.

### Abbreviation expansion (Task 6)

A lone genus expands an abbreviation only with a COL pair, italics, markup or a new-name act marker; the document's own
combination comes first, then a COL pair; an expansion from a rejected source is undone unless another accepted name has
the genus (`docs/indexing.md`, "Abbreviation expansion"). Defaults, dictionary 317037, label `task6b`, against the
rule-on run above (label `rule-on3`); the same jar without this change (label `pre-task6`) gives exactly the `rule-on3`
counts. STRICT; mode B is `--cache-only`, per document, so there a name counts by its text and an expansion changes the
score.

| Target | Row | tp / fp / fn before | tp / fp / fn after |
|---|---|---:|---:|
| Curated dev A | names | 191 / 2 / 15 | 191 / 2 / 15 |
| Pensoft dev A | names | 26,007 / 1,061 / 1,109 | 26,007 / 1,061 / 1,109 |
| Pensoft dev B | names | 6,667 / 1,023 / 1,056 | 6,775 / 783 / 948 |
| Pensoft dev B | kind:ABBREVIATED | 1,382 / 329 / 376 | 1,490 / 89 / 268 |

BINOMIAL and UNINOMIAL rows are unchanged on all three targets, and so is every row of curated dev A and Pensoft dev A:
span scoring does not look at the name. There the change shows in "name correct" (matched spans whose gold has a full
name): Pensoft dev A abbreviations 7,032 of 7,674 before, 7,374 after (all kinds 20,754 and 21,096 of 21,621). Curated
gold has no full names.

In mode B 15 documents gain and 2 lose one name each, both to the COL pair, and in both the text agrees with COL rather
than with the gold: "Candidiopotamon (… between C. rathbuni … and C. penglai Shih, Naruse & Schubart, 2023"
(`zookeys.1244.148112`, gold Cantopotamon penglai) and "the type species of the genus Epiplema, E. acutangularia"
(`zookeys.1251.145353`, gold Eversmannia acutangularia).

### Genus guard (Task 11)

The genus guard (`docs/indexing.md`, "Genus guard") on the curated dev split, salience defaults, dictionary 317037,
gnfinder v1.5.0: `tune-salience --corpus eval/corpus/curated --split dev --eval-only`, without and with
`--genus-guard`. 8 of the 30 scored documents have main-subject labels (9 labels).

| Guard | P | R | F1 | tp | fp | fn |
|---|---:|---:|---:|---:|---:|---:|
| off | .545 | .667 | .600 | 6 | 5 | 3 |
| on, four supports | .556 | .556 | .556 | 5 | 4 | 4 |
| on, five supports (with the qualifier) | .545 | .667 | .600 | 6 | 5 | 3 |

With the first four supports the guard demoted two genera, and both are real main subjects:

- Gracilaria (`openalex:W7114795836`), a gold main subject: "Gracilaria sp." in the title and abstract, no species.
- Besnoitia (`openalex:W4408298287`): the eval counted it as a false positive removed, but only because the gold
  writes the title's all-caps "BESNOITIA" and the scorer does not fold case. The abstract has "Besnoitia spp." and "B.
  darlingi", which stays an abbreviation and so does not support the genus.

Both have "sp." or "spp." right after the genus, which the finder records as the mention's qualifier. With the
qualifier as a fifth support the guard demotes nothing on the curated dev split: Gracilaria is a main subject again,
and Besnoitia is too, so it is back among the false positives of the eval (gold "BESNOITIA", the case mismatch above),
and "BESNOITIA" stays a false negative. The guard removes no false genus there either: none of the split's false
positives is an unsupported lone genus. They are binomials (Canis aureus, Streptopelia senegalensis, Cytisus
ruthenicus), Besnoitia, and Didelphis, which "Didelphis virginiana" supports (the gold writes it "DIDELPHIS"). The
falsehits measurement follows once that corpus has its gold.
