# History backfills last, Broad on names of any rank — design

Status: approved by Markus 2026-12-14 (both parts decided in conversation).

## Why

1. **Queue.** `BACKFILL` is the lowest of three priorities, but it serves two kinds of work: the bulk history (the OpenAlex
   snapshot backfill and the RESOLVE_CONTENT chains it queues, route backfills, the Crossref history: 1.5 million queued
   tasks on 2026-12-13) and small upkeep (onboarding a journal just followed, route checks, feed discovery, sampling,
   discovery offers, identifier lookups of live works, title translation). The queue orders by priority, then
   `run_after`, so upkeep queued today waits behind every older history task: the 154 onboardings of 2026-12-13 and the
   two `SAMPLE_FOLLOWED` tasks would wait for weeks. Rule wanted (Markus): history last, all live and daily upkeep first.
2. **Broad.** The levels (2026-12-13) made Broad "at least 0.2 species-level names per work". That is stricter than the
   rule before levels (exclude below 0.1 names of any rank per article): Nature (0.043 species per work), Science, Cell,
   Nature Communications, fossil journals that name genera (Revue de Micropaléontologie, Journal of Nannoplankton
   Research) and natural-history journals came out `NONE`. Markus: go back to the former definition, 0.1 names of any
   rank per work, so the fossils come back.

## Approaches

- Queue: (A, chosen) a fourth priority `BACKGROUND` between `REPROCESS` and `BACKFILL`, with `BACKFILL` kept for the
  history only; (B) move upkeep to `REPROCESS`: no new level, but upkeep would again wait behind a finder rollout,
  `RESCORE_SALIENCE {"all":true}` or an XR replacement, which also run at `REPROCESS`.
- Broad: (chosen) names of any rank, not OTU, 0.1 per work; (rejected) species names at 0.04: a ratio of species names
  does not separate Nature from farm-engineering journals and still loses the fossil journals.

## Design

### Priorities

- `TaskPriority`: `LIVE(0)`, `REPROCESS(1)`, `BACKGROUND(2)`, `BACKFILL(3)`. The claim order (`priority, run_after, id`)
  and its index are unchanged.
- `BACKFILL` only where the history is queued: `BACKFILL_FILE` (`BackfillHandler`), the snapshot works'
  `RESOLVE_CONTENT` (`BackfillFileHandler`), `RouteBackfill` (layer jobs in `BACKFILL` mode and
  `HARVEST_CROSSREF_HISTORY`), BLR in `BACKFILL` mode (`BlrLayer`). Follow-ups inherit as today. An admin task posted
  with `"priority":"BACKFILL"` gets the new lowest level by name.
- Every other enqueue that says `TaskPriority.BACKFILL` today says `BACKGROUND` (indexer and `web`'s
  `AdminSourceController`).
- Migration V29 moves the queued and running history from code 2 to 3: types `BACKFILL` and `BACKFILL_FILE`, layer jobs
  (`HARVEST_%`) whose payload `mode` is `BACKFILL`, and any task whose payload `workId` names a work of origin
  `BACKFILL`. Everything else at code 2 stays and is now `BACKGROUND` (the two `SAMPLE_FOLLOWED` tasks and the 154
  onboardings run ahead of the history after the deploy, nothing re-queued). DONE and DEAD rows are not rewritten:
  their old code 2 reads as `BACKGROUND` (history, accepted).
- `web` must deploy with the indexer (`TARGET all`): an old `web` cannot read code 3.
- Admin Status page: the task-flow columns gain `BACKGROUND`.

### Broad on names of any rank

- Figure `names_per_work` (V30, `source.names_per_work real`): distinct names in title or abstract outside the
  references per work, any kind but `OTU` (so genera, families and species). Index: in `levelBase` beside
  `speciesPerWork`. Sample: `source_sample.names_per_article`, which already counts distinct non-OTU names per article.
- Rule (first met wins): `TAXONOMIC` acts ≥ 0.05; `SPECIES` species-level names ≥ 1.0 per work; `BROAD` names of any rank
  ≥ `garrulus.levels.broad-names`, now **0.1** and redefined as any rank; else `NONE`.
- `CATEGORISE_SOURCES` also re-derives, from the stored figures of the newest sample, the level of every measured
  (`level_set_by` MEASURED) journal whose `level_basis` is `SAMPLE`, so a threshold change reaches sample-measured
  journals at the next night without new samples (my call: otherwise this change would reach them only when each is
  sampled again).
- Admin: items, detail and the Journals page show names per work beside species per work. The public API is unchanged;
  the About page states the new Broad rule.

### Admin link (added 2026-12-14)

An admin (`me.admin`) looking at a journal's public page sees a link to `/admin/journals/<id>`; nobody else does.

## Left to the builder

Test names, the exact SQL of the migration and the mapper, wording of docs beyond the rules stated here.
