# Working through duplicate journals — design

Approved approach: A (OpenAlex aliases), Markus 2026-12-11. Follows the journal merge
(`2026-12-11-journal-merge-design.md`) and the review of garrulus.app's "Possible duplicates" list on 2026-12-11.

## Why

The list held 57 groups. About 40 are different journals with one title (homonyms); most of the real duplicates come
from OpenAlex keeping one journal as two sources (print and online, old and new ISSN), which the merge refuses because
both rows carry an OpenAlex id; and a batch of journals added by ISSN created new rows next to existing ones because it
named an ISSN the existing journal did not hold. The admin should be able to empty the list: merge what is one journal,
dismiss what is not, and be warned before adding another duplicate.

## Goals

1. Merge two journals that both have OpenAlex ids. The kept journal keeps its id; the removed one's becomes an **alias**
   of the kept journal, so works of both OpenAlex sources are harvested and filed under it, and the removed source never
   comes back as a new journal.
2. Mark a group of the duplicates list as **not duplicates**; it leaves the list until a new journal with that title
   key joins it.
3. Adding a journal by ISSN reports **journals with the same title** (form and API answer).

**Non-goals.** No aliases for anything else: ISSNs are a list and move with a merge, routes and source identifiers move,
the Garrulus id has its redirect. The removed journal's title variant and non-admin homepage are not kept. No seeding
flag for split OpenAlex sources (the list shows them; after a merge the alias keeps them out). Old series found through
COL references are not offered as predecessors (the admin sets CEASED / continued by).

## Approaches (for goal 1)

- **A. Alias table (chosen).** `source_openalex_alias` maps a removed OpenAlex id to the kept journal; every place that
  looks a journal up by OpenAlex id also reads it. One table, about six readers.
- B. Drop the removed id: cheap, but works only that OpenAlex source carries are no longer harvested and the monthly
  seeding re-creates it as a candidate (back in the list).
- C. Link two rows without merging: works and follows stay split; nothing is solved.

## Design

### OpenAlex aliases (V19)

- `source_openalex_alias (openalex_id text PRIMARY KEY, source_id bigint NOT NULL REFERENCES source ON DELETE CASCADE,
  added_at timestamptz NOT NULL DEFAULT now())`. An id is never both an alias and a `source.openalex_id` (kept by the
  merge under the identity locks).
- `MERGE_SOURCE` no longer refuses different OpenAlex ids: the removed journal's id is written as an alias of the kept
  one, and the removed journal's own aliases are repointed (as `source_redirect` is). The automatic fold keeps refusing
  them (unchanged: it never merges two OpenAlex sources by itself). A fold or merge of a journal that holds aliases
  moves them to the survivor (`moveToHolder`).
- History of the alias source: when the kept journal is followed (CORE/BROAD, active, not CEASED) and onboarded, the
  merge queues an OpenAlex onboarding pass for the alias id alone (the last 120 days, as `ONBOARD_SOURCE` reads them,
  works filed under the kept journal); older years come with the snapshot `BACKFILL` (which also reads aliases). A kept
  journal not yet onboarded gets its normal onboarding, which reads its id and its aliases.
- The rule for readers: an alias counts wherever an OpenAlex source id is **mapped to a journal or used to fetch a
  journal's works**, and wherever an OpenAlex id is **looked up to find a journal**. It does not count where a journal's
  own id is only reported or tested for presence (sampling, which only reads candidates; `LINK_SOURCE`; the Europe PMC
  probe; route lifecycle checks; layer health).
- Readers:
  - `SourceMapper.findByOpenalexId` finds a journal by its id or an alias (one query), so the candidate registry,
    seeding, identification (`JournalCompletion`) and the fold treat an alias as the kept journal.
  - Seeding: an OpenAlex source that is an alias adds its `SEED_TOPIC` signal to the kept journal under the signal key
    of the alias id (the journal's own signal keeps its counts) and writes nothing else (no upsert of the removed
    source's title, ISSNs or tier).
  - The OpenAlex live harvest, sweep and onboarding filter by the kept journal's id and its aliases (a batch counts
    ids, not journals, toward its 50; a batch whose journals changed restarts as a trimmed batch does today); the
    snapshot backfill, the Crossref harvest's OpenAlex lookup and the OpenAlex re-check map an alias to the kept journal.
  - Writers of `source.openalex_id` (seeding adoption, identification, the registry, the fold) find the holder through
    `findByOpenalexId`: an OpenAlex answer equal to one of the journal's own aliases counts as its own (nothing written);
    one held by another journal as an id or an alias is "held elsewhere", as today. No database trigger.
  - `ADD_SOURCE {"openalexId"}` of an alias acts on the kept journal, as for a known journal today.
  - The identity locks of a journal include its aliases.
- Web: the merge endpoint drops the 409 "different OpenAlex ids"; the dialog says, when both have one, "The removed
  journal's OpenAlex source becomes an alias: its works are harvested under the kept journal." The admin journal page
  lists the aliases (`aliases`, OpenAlex ids, in the admin detail); the admin search `q` finds a journal by an alias.

### Not duplicates (V19)

- `source_distinct (a bigint, b bigint, marked_at timestamptz NOT NULL DEFAULT now(), PRIMARY KEY (a, b), CHECK (a < b),
  both REFERENCES source ON DELETE CASCADE)`: two journals an admin judged different.
- A group is hidden when every pair in it is marked (marks from separate calls add up). A new journal joining the group
  brings it back (its pairs are not marked).
- `POST /api/admin/sources/duplicates/dismiss {"ids":[…]}` marks every pair of the ids (2 to 20, all existing; they need
  not share a title key); `POST …/duplicates/undismiss` with the same body unmarks. `GET
  /api/admin/sources/duplicates?dismissed=true` lists the hidden groups in the same shape.
- A merge or fold moves the removed journal's marks to the survivor; a pair that would join the survivor with itself,
  or one the survivor already has, is dropped.
- Journals page: "Not duplicates" per group (no confirmation; undo from "Show dismissed").

### Warning when adding by ISSN

- `POST /api/admin/sources` (ISSN form) answers 202 `{"id","similar":[{id,title,tier}]}` (the task id as today) with the journals whose title has
  the same `JournalTitleKey` (any tier). Nothing is refused.
- The "Add a journal" form shows the warning on title blur for the ISSN form too, as the ISSN-less form does.
- `scripts/m6d-research-journals.sh` prints `similar` when present.

## Calls made in this design (to check)

- The automatic fold still never merges two OpenAlex sources; only an admin does.
- A seeded alias writes only a signal, so the removed OpenAlex source's metadata never overwrites the kept journal.
- "Not duplicates" needs no confirmation (undo exists).
- Aliases are not public (no change to `/api/sources/{id}`).
- The merge of a journal with an OpenAlex id queues the alias's 120-day onboarding pass (OpenAlex budget: one onboarding
  per merge); older years wait for the snapshot backfill.
- An alias's seeding signal is kept under its own key, not summed into the journal's.

## Left to the builder

Names of mapper methods, the exact SQL of the OpenAlex filter with aliases (OpenAlex accepts `|`-joined ids), the
placement of the new buttons.
