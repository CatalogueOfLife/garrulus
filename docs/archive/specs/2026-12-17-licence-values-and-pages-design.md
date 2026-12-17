# Licence values per work, licence pages managed by admins, and policy change checks

Status: approved in conversation with Markus on 2026-12-17 ("good, build it"), written up for planning.
Built 2026-12-17 (V34; not yet deployed). Reference: `docs/content.md`, "Licence values and pages" and "Licence pages".

## Why

A journal's open access policy page that publishers deposit as the licence URL is mapped to a licence code by hand
(`indexer/src/main/resources/licence-pages.tsv`, read by `LicencePolicy`). Three problems:

- Mapping a page needs a commit and an indexer deploy, while new pages arrive weekly (13 Elpub pages on 2026-12-17).
- A mapping is a snapshot of the page on the day it was read. Journals change their policies; nothing notices.
- A work keeps only its interpreted licence (`work.license`). The raw value is thrown away, so a new or changed mapping
  (or a parser change such as SPDX URLs) never reaches works already stored, unless they happen to be harvested again.

## What

1. **Every raw licence value per work is kept**, with the layer it came from, next to the interpreted licence on the
   work. When the interpretation of a value changes, every work that carries it is re-evaluated.
2. **Licence pages live in the database** and are managed on the admin Status page: read a page, map it to a code, see
   its history, confirm or remove it. The TSV goes.
3. **A monthly check** re-reads every mapped page, extracts only the policy text (not the page around it, so a site
   redesign does not count as a change) and compares its hash with the one confirmed by an admin. A changed policy
   **suspends** the mapping: its works count as closed until an admin confirms or remaps it.
4. **When a work's licence changes**, its full text follows: closed now means the kept full text is withheld or removed;
   open now means it is kept (from the PDF already stored where there is one, else fetched again).

## Goals, non-goals, anti-goals

- Goal: mapping a page is an admin action that takes effect for all works carrying it, old and new, without a deploy.
- Goal: a policy change is noticed within a month and fails safe (closed).
- Goal: the recomputed licence of a work equals what a fresh harvest would give it.
- Non-goal: managing the open licence set (`GARRULUS_CONTENT_OPEN_LICENCES`) or the parser rules (CC, OGL, SPDX) in the
  UI. They stay config and code.
- Non-goal: licences of content routes (`content.license` from a JATS `<license>`, the PMC bucket's code). They describe
  that content and are not stored per value here; their misses stay in `licence_unmapped` as today.
- Anti-goal: a cosmetic page edit or a site redesign deletes full text or costs re-downloads. Suspension only withholds.
- Anti-goal: full text kept or served under a licence that no longer allows it.

## Decisions taken in the conversation

- Link every work to the exact licence values found (all values, CC URLs too), keep the interpreted licence on the work,
  and reprocess the affected works when a value's interpretation changes (Markus).
- A changed policy suspends the mapping (closed); once confirmed open, the works are picked up again (Markus).
- Suspension withholds but deletes nothing; only a confirmed change to closed (remap, removal, parser change) removes
  kept full text (proposed, accepted).
- Hash only the extracted policy text, not the page (Markus).
- Titles, abstracts, names, listing, search and alerts are unaffected by a licence; only keeping and serving full text
  is (confirmed).
- Existing works get their values from a one-off Crossref licence backfill, admin-started (proposed, accepted).

## Approaches considered (for re-evaluating works)

- A: record work–page links only for mapped pages. Small, but a new mapping never reaches older works.
- B: record links for mapped and unmapped page URLs. Covers new mappings, still special-cases pages.
- C: no record; re-harvest the journal from Crossref on confirm. Indirect (host to journal guessing), costs calls.
- **Chosen (Markus): store every value per work and layer**, CC URLs and plain codes too. One mechanism covers page
  mappings, suspensions and parser changes, and makes the recomputed licence exact.

## Design

### Data (migration V34; the search cleanup planned as V34 becomes V35)

- `licence_value (id serial PK, value text UNIQUE, code text, page_key text, interpreted_at timestamptz)`: each distinct
  raw value once, as the layers saw it (trimmed, whitespace collapsed, at most 300 characters, as `LicenceMisses`
  stores it). `code` is the interpretation last applied to works (null: maps to nothing); `page_key` is set when the
  value is a URL whose page key is or was a licence page (lets the reinterpretation find a page's values without
  scanning all).
- `work_licence (work_id bigint REFERENCES work ON DELETE CASCADE, layer text, ord smallint, value_id int REFERENCES
  licence_value, seen timestamptz, PRIMARY KEY (work_id, layer, ord))`, index on `value_id`. A layer's values for a work
  are replaced as a whole on each harvest of that layer (unchanged values: no write). Work merges move the rows like
  `work_sighting`.
- `licence_page (page_key text PK, code text NOT NULL, state text CHECK (ACTIVE, SUSPENDED), read_url text NOT NULL,
  selector text, policy_text text NOT NULL, policy_hash text, note text, confirmed_by text, confirmed_at timestamptz,
  created timestamptz, last_check_at timestamptz, last_check_outcome text CHECK (SAME, CHANGED, NO_POLICY,
  UNREACHABLE, BASELINE), last_check_text text, last_check_hash text, unreachable_since timestamptz, suspended_at
  timestamptz)`. `policy_hash` null means no baseline yet (the 18 rows moved from the TSV): the first check stores its
  hash as the baseline (`BASELINE`) without suspending.
- `licence_page_event (id bigserial, page_key text, at timestamptz, actor text, action text CHECK (CREATED, CONFIRMED,
  RECODED, REMOVED, SUSPENDED, BASELINE), old_code text, new_code text, policy_hash text, note text)`: the history that
  git gave the TSV. Rows stay when a page is removed.
- `licence_page_read (id bigserial, url text, selector text, state text CHECK (QUEUED, RUNNING, DONE, FAILED), reason
  text, final_url text, policy_text text, policy_hash text, requested_by text, created timestamptz, finished
  timestamptz)`: a "read this page" request from the UI, as `site_lookup` is for journal lookups. Purged after 30 days.
- The migration copies the TSV rows into `licence_page` (`read_url` `https://<page_key>`, ATR's
  `https://atr.vsu.edu.ph/index.php/ATR/open-access`, `policy_text` "moved from licence-pages.tsv, checked <date>",
  `policy_hash` null, an event `CREATED` by `licence-pages.tsv` dated with the TSV's `checked`), deletes the
  `licence_unmapped` rows of the pages now mapped (as V11 did), and adds `LICENCE_PAGE_CHANGED` and
  `LICENCE_PAGE_UNREACHABLE` to `admin_notice_kind_check`.

### Interpretation

- `LicencePolicy` gets one interpretation for a single value, `interpret(value)`: a URL through `urlCode`, anything
  else through `normalise` when that gives a code, else null. Layer-specific forms that the layers read today and
  `interpret` does not (OAI `dc:rights` wording, feed CC words; the builder checks each layer's parser) move into it.
- A layer's licence is `LicencePolicy.layerLicence(layer, values)`: the first value that interprets to a code, in the
  layer's order. OpenAlex keeps today's behaviour (its value lower-cased, a code or not: `other-oa`,
  `publisher-specific-oa`), so `layerLicence(OPENALEX, …)` is `normalise` of its single value. Each layer hands its raw
  values in order to `HarvestedWork` and sets `Work.license` from `layerLicence`; the existing layer tests pin that the
  codes do not change.
- The page table replaces the TSV inside `LicencePolicy`: a `LicencePages` component in the indexer loads
  `licence_page` (ACTIVE rows give their code; SUSPENDED rows give null but are known as suspended) and reloads every
  minute and right after a page task of its own; `urlCode` reads its current snapshot (static holder, as the TSV map is
  now, so the parsers stay static). Tests set the snapshot.
- A work's licence from its values: each layer with values gives `layerLicence`; the work's licence is the one of the
  best-ranked layer (`Layer.accessRank`) with a non-null licence, the latest `seen` among equal ranks, which is what
  `WorkMerger` arrives at. A work whose `access_layer` has no stored values (harvested before this feature) counts
  `work.license` as that layer's licence, so a partial record never loses it.

### Re-evaluation

- `LICENCE_REINTERPRET` (`{"page":"<key>"}` or `{}` for all values; REPROCESS; dedup per page and minute) interprets
  each value again (all values, or those with that `page_key`) and compares with `licence_value.code`. For each value
  whose code changed it writes the new code and enqueues `LICENCE_APPLY` for its works in batches (`{"workIds":[…],
  "withhold":bool}`, REPROCESS). `withhold` is true when the value went to null because its page is SUSPENDED.
- Enqueued by: web after every page change (create, recode, confirm, remove), the monthly check on a suspension, and
  the indexer at start (key `licence-reinterpret:<version>` with the build version, so a parser change in a deploy
  reaches stored works once).
- `LICENCE_APPLY` per work: recompute the work's licence from its values; when it differs from `work.license`:
  - write `work.license` (and nothing else of the access fields);
  - PDF candidates (`work_pdf_link`) and stored PDFs (`work_pdf`) of the layers whose licence changed and whose
    licence equals that layer's old licence take the new one (their licence came from the same value);
  - content rows whose governing licence is the work's (routes `OPENALEX_TEI`, `ABSTRACT`, `GROBID_LOCAL` through
    `PdfRoute.governing`) get the new governing licence and `retained = isOpen(new)`:
    - kept to not kept: `retained = false`; unless `withhold`, the raw and document blobs are deleted when no other
      retained content row references them (`BlobStore.delete`, new). The web stops serving at once (it serves only
      retained rows).
    - not kept to kept, blobs still there (withheld earlier): `retained = true`, nothing fetched.
    - not kept to kept, blobs gone, or a work without full text that is now open: `RESOLVE_CONTENT
      {"workId","freeOnly":true}` at REPROCESS; the PDF route converts a PDF already stored without downloading it.
  - the PDF files themselves move between `pdf-open` and `pdf-closed` by the next `PDF_STORE_SYNC`, which already
    follows `work.license`; `LICENCE_APPLY` enqueues one (dedup per day) when it changed any work with a stored PDF.
  - names, mentions, the index, search documents and alerts are not touched (the licence is not in them).

### Licence pages in the UI

On the Status page's Licences tab, above the unmapped values:

```
Licence pages                                         [Map a page]
Page                                      Code   State      Confirmed        Last check
resar.elpub.ru/jour/about/editorialpolic… cc-by  active     2026-12-08 TSV   2027-01-01 same
kamniro.elpub.ru/jour/about/editorialpo…  boai   SUSPENDED  2026-12-17 MD    2027-01-01 changed  [Review]
```

- **Map a page** (also a "Map" action on each unmapped URL value): URL (prefilled), optional CSS selector, **Read**.
  The read runs in the indexer (`LICENCE_PAGE_READ`, LIVE) and the dialog polls (as the journal lookup does), then
  shows the extracted policy text, the URL actually read and the page key. The admin picks a code (`cc-by…`, `cc0`,
  `public-domain`, `ogl`, `boai`) and an optional note, and saves. Saving requires a finished read; it stores the text
  and its hash as the confirmed baseline.
- **Review** (a changed or unreachable page): the confirmed text beside the new one (words added and removed marked),
  then Confirm (same code; new baseline), Change code, or Remove.
- **History** per page from `licence_page_event`. **Edit** changes code, note, read URL or selector (a changed read URL
  or selector needs a new read).
- Every change records the admin (ORCID of the admin session, else `token`).

Endpoints (admin, `X-Admin-Token` or an admin session, not in `openapi.yaml`):
`GET /api/admin/licence-pages`, `GET /api/admin/licence-pages/events?page=`, `POST /api/admin/licence-pages/reads`
(`{url, selector}` → 202 `{id}`), `GET /api/admin/licence-pages/reads/{id}`, `PUT /api/admin/licence-pages` (`{page,
code, readId, note}`: create or recode, needs a DONE read), `POST /api/admin/licence-pages/confirm` (`{page}`: takes the
last check's text and hash), `DELETE /api/admin/licence-pages?page=`. Each change enqueues `LICENCE_REINTERPRET
{"page"}` and deletes that page's `licence_unmapped` rows.

### Policy extraction

`PolicyExtractor.extract(html, url, selector)` → text or null, with jsoup:

1. a selector given: the text of the elements it selects;
2. the URL's fragment names an element (`id` or `name`): a container's text; a heading's section (the heading and its
   following siblings up to the next heading of the same or a higher level);
3. a heading whose text names the policy ("open access", "открытого доступа", "свободного доступа", "licen[cs]e",
   "лицензи"): its section;
4. the main content: `[role=main] .page`, `main`, `article`, `[role=main]`;
5. else null (`NO_POLICY`).

The text is NFC, whitespace collapsed, trimmed; the hash is SHA-256 hex of it. Seen on 2026-12-17: old Elpub pages wrap
the policy in `<div id="openAccessPolicy">` (rule 2), the newer Elpub template has only an `<h3>` (rule 3), OJS static
pages put it in `[role=main] .page` (rule 4). Tests use those three shapes.

### Monthly check

`LICENCE_PAGE_CHECK` (`{}`; cron `garrulus.licences.page-check-cron`, default the 1st of the month 04:00; BACKGROUND;
admin may enqueue it) reads every page through `PoliteHttp` (crawl policy, robots, spacing) and extracts as above:

- same hash: `SAME`; no baseline yet: `BASELINE` (stores it, an event);
- different hash or no policy found: `CHANGED`/`NO_POLICY`, state SUSPENDED, `suspended_at`, an event, a notice
  `LICENCE_PAGE_CHANGED` (dedup per page and new hash), `LICENCE_REINTERPRET {"page"}`;
- unreachable (I/O, 4xx, 5xx, crawl refused): `UNREACHABLE`, `unreachable_since` kept from the first failure; not
  suspended until it has been unreachable for 60 days (two monthly checks), then suspended with a notice
  `LICENCE_PAGE_UNREACHABLE`. A later success clears `unreachable_since`.

A suspended page is still checked; it stays suspended until an admin confirms it, even if the text returns.

### Backfill of existing works

`LICENCE_BACKFILL` (`{"afterId":0,"batch":100}`, admin only, BACKGROUND; continues per batch) asks Crossref for the
licence of works with a DOI in id order (`/works?filter=doi:…,doi:…&select=DOI,license`, 100 per request through the
existing client and its polite pool) and stores their `CROSSREF` values, then `LICENCE_APPLY` for works whose licence
would change. Other layers fill their values on their next harvest. Runs only with Markus's go-ahead after the deploy.

### Docs

`docs/content.md` (unmapped licences, licence pages, re-evaluation), `docs/running.md` (the new task types and the
cron), `docs/merge-ranks.md` (the work's licence from stored values), README "Configuration" (the cron property) and
"Protocols" (the monthly policy page reads), `/protocols` page, `CLAUDE.md` (V35 for the search cleanup, the backfill
waiting for go-ahead), `docs/search.md` (V34 → V35).

## Left to the builder

- Where exactly each layer's raw values are collected, and whether OAI/feed special forms fit `interpret` or stay as a
  layer rule inside `layerLicence`.
- Batch sizes of `LICENCE_APPLY` and the backfill; the selector syntax check (jsoup) on save.
- The diff display in Review (word level is enough).
