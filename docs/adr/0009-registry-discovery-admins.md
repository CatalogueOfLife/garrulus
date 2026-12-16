# ADR-0009: Journal registry, discovery, registration, admins

Date: 2026-11-20. Status: accepted.

## Context

M6a opened more doors for works. M6b decides which journals are followed at all: a registry with one row per journal,
automatic discovery of candidates, user registration of missing journals, an admin role with admin pages, candidate
sampling, ceased journals and a discipline vocabulary. The design is
`docs/archive/specs/2026-11-19-m6-layered-harvesting-design.md` (M6b sections); this ADR records what was built and
the rulings made on the way, which override the spec and the plan where they differ. Configuration, task types and
endpoints are in `docs/journal-registry.md`, `docs/journal-levels.md` and `docs/journal-admin.md` and are not repeated here. The dev check is `docs/archive/dev-checks/m6b-dev-check.md`. M6c follows.

Binding constraints: **free only**, every handler idempotent, every outage defers without using an attempt (ADR-0004),
**nothing a user registers or discovery finds is harvested before an admin promotes it** (a discovered journal is a
`CANDIDATE`), expand-only migrations: **one migration, V19** (plus the fix wave's V20, below).

## Decisions

### V19 and the registry

V19 adds, in one expand-only file: the source's publication status (`publication_status`, `ceased_reason`,
`last_issue_year`, `continued_by`, `status_set_by`, `status_changed`), dormancy (`dormant_*`), `candidate_score`, the
discipline columns, DOAJ's `doaj_discontinued` and `successor_issns`, and the tables `source_signal`, `issn_link`,
`pkp_beacon`, `discovery_title`, `discipline`, `discipline_mapping`, `source_classification_raw`, `source_sample`,
`source_registration`, `admin_notice`, plus `source_route.long_restarts`. The origin check gains `DOAJ`, `PKP_BEACON`,
`PLAZI`, `COL_REFERENCES`, `BLR`, `REGISTERED`.

**`CandidateRegistry` is the only door** for a journal that is not already a followed one: discovery, registration and
the seeding offer a candidate and never insert a `source` row themselves.

- **Matching order:** any ISSN, then the ISSN-L (own `issn_link` table, filled by `REFRESH_ISSNL`), then the OpenAlex
  id; the first hit is the existing source and the offer adds its signal.
- **Only evidence widens an identity** (fix wave): an offer whose ISSNs come from Crossref, OpenAlex or DOAJ (DOAJ
  discovery, a Plazi or COL title resolved by Crossref; completion and seeding write directly) unions its new ISSNs into
  a live existing source and folds what then shares a key. Every other offer (PKP Beacon, COL ISSN groups, BLR, a
  registration) is **signal-only** on an existing source: self-declared ISSNs typed by an OJS manager or found on a
  page are no identity evidence, and one wrong cell must not widen a followed journal or cascade into folds. A new
  candidate may still start from them; `IDENTIFY_SOURCE` then confirms it from the services.
- **Placeholder ISSNs:** `Issn.normalise` rejects `0000-0000` (it passes the check digit; forms and OJS use it for
  "none") through a small blocklist, like an invalid ISSN.
- An offer with no valid ISSN and no OpenAlex id is rejected with a WARN. Without the ISSN-L table the registry matches
  by plain ISSN and OpenAlex id; print/e-ISSN pairs then meet only through `IDENTIFY_SOURCE`.
- **Locks:** one transaction takes `pg_advisory_xact_lock` on **all identity keys** (every ISSN, every known ISSN-L, the
  OpenAlex id) **sorted** (`IdentityLocks`), so two offers with overlapping keys serialise and cannot both create a
  row. A lost deadlock (40P01) defers the task by a minute without an attempt.
- **Fold:** after every identity write inside the locked transaction, any other source sharing an ISSN, the ISSN-L or
  the OpenAlex id is a duplicate. `SourceFold` runs **to a fixpoint** (the survivor's grown keys are scanned again).
  **The loser is chosen by foldability, not by age** (fix wave; it was always younger into older, so a followed
  journal younger than its candidate duplicate never folded): only a `CANDIDATE` without works, without an `ACTIVE`
  route, with no admin curation (`tier_set_by` or `discipline_set_by` = ADMIN) and without a different OpenAlex id can
  fold. A candidate therefore folds into a followed, curated or EXCLUDED partner whatever the ids; of two foldable
  candidates the younger folds into the older; when neither can fold, WARN and both stay (a held OpenAlex id is then
  not written, nor are the ISSNs of that OpenAlex answer, which would cement two sources sharing them). ISSNs, OpenAlex
  id, signals, routes, raw rows, samples, registrations and follows move; the loser is deleted. A fold into a
  CORE/BROAD survivor verifies the moved PENDING routes. The holder of an OpenAlex id is re-read after its keys are
  locked. An `ACTIVE` route counts against folding only once it harvested (`last_ok` or `onboarded_at`). The fold's
  delete only removes a candidate without admin curation, so a concurrent admin promotion wins (the fold rolls back; the
  admin PATCH locks the row in one transaction). A registration that waited as a candidate and lands on an EXCLUDED
  survivor counts as a direct hit on it: no "declined" mail, since no admin decided anything.
- **Seeding and `ADD_SOURCE`** write through the same sequence (`SeedUpsert`, fix wave): one transaction under the
  identity locks finds the source by its OpenAlex id, else adopts an ISSN-only source found through its ISSNs, upserts
  the row, writes the tier (an admin's for `ADD_SOURCE`) and folds the duplicates. An admin adding a journal that
  discovery or a user registered gets one source, and the registration is covered.
- **Deadlocks:** only SQLState 40P01 in the cause chain defers (a minute, no attempt); a lock timeout or another
  pessimistic failure uses attempts like any error. The completion stops when its source was folded into a ceased
  journal (ceased journals get no calls).
- **ISSN-L table off by default.** `REFRESH_ISSNL` streams the ISSN IC zip; its URL is the undocumented file the "on
  demand" form serves. `garrulus.discovery.issnl.enabled` is **false** until Markus confirms the URL may be used.
- **Free-text ISSN extraction** (`Issn.all`) accepts only the **hyphenated** form (hyphen or en dash) anywhere, and
  space, NBSP or glued forms only directly after an ISSN **label** (ISSN, ISSN-L, eISSN, pISSN, e-ISSN, p-ISSN, optional
  colon); never after `/` or `.` (DOI suffixes, page ranges, dates). Structured fields go through `Issn.normalise`.

### V20 (fix wave)

Expand-only: stored ISSNs are upper case in the hyphenated form (seeding stores OpenAlex's ISSNs through `Issn.stored`;
V20 back-fills existing rows, idempotently), so `findByIssn` compares `issn_l = x OR issns @> ARRAY[x]` and uses
`source_issn_l_idx` and the GIN `source_issns_idx` (it was a sequential scan through `upper()` over `unnest`). V20 also
indexes the foreign keys V19 added: `source_registration (source_id)` (every fold's move, `ON DELETE SET NULL`, the
admin list) and `source (continued_by)` (partial, the FK check of every fold's delete). M6c's migrations start at V21.

### Identification (`IDENTIFY_SOURCE`)

Queued by the registry for every new candidate; completes the source step by step, each step written at once:
ISSN-L from `issn_link`, Crossref `/journals/{issn}`, OpenAlex (a spent budget skips the step), DOAJ, a PKP Beacon
OAI route hint, then the Europe PMC probe and the derived disciplines. **DOAJ is the `in_doaj` authority** while its
switch is on (OpenAlex's flag is then ignored); DOAJ's pissn/eissn are unioned into the identity, so a shared ISSN
folds duplicates. A CEASED or deleted source is skipped.

### Discovery origins

`DISCOVER_SOURCES` per origin, monthly (`DiscoveryScheduler`), each with its switch; all offers at `BACKFILL`; start
values to tune after the first real month:

- **DOAJ** by LCC subject codes (QL, QK, QH1-278.5, QR, QH540-549.5, QE701-760; about 600 journals; Biology (General)
  is left out), one page of 100 per task.
- **PKP Beacon** table (CC0) loaded into `pkp_beacon` in one transaction; offered when the context name passes the
  keyword filter (include/exclude terms at word starts, accent-folded) and the endpoint is alive (`records2025 >= 5` or
  a response within 365 days), with a PENDING OAI route hint. The hint also reaches a journal the registry already
  holds (fix wave): its OAI route is added PENDING/DISCOVERED unless it has an OAI route with that base and set, and
  `VERIFY_ROUTE` runs at once only when the journal is followed. A registration's route hint never reaches a known
  journal.
- **Plazi** treatment statistics for three years, summed per journal label, at least 3 articles. **COL references**
  grouped by ISSN, else by container-title key, at least 10 references (the 2000 biggest title groups). Titles go to
  `discovery_title`; phase 2 asks Crossref `/journals?query=`.
- **Ambiguous-title rule:** two or more exact-key Crossref hits with **different ISSN sets** leave the title
  unresolved (`resolved_at` set, no ISSNs). The spec forbids attaching evidence to the wrong journal; the plan's
  "first item" was dropped. A resolved or unresolved title is looked at again after 180 days.
- **BLR**: `layer_unmatched` DOIs of the last 12 months by ISSN, at least 2 DOIs; `lastSeen` is dated evidence of life.
- **Seeding** (`SEED_TOPIC`) now writes a signal, adopts an ISSN-only candidate (sets its OpenAlex id) instead of
  adding a row and never re-tiers a CEASED source.
- A per-row failure of an offer is logged (WARN with ISSN and title) and counted; outages and deadlock deferrals
  propagate. The snapshot backfill still imports works of ceased journals.

### Signals

`source_signal (source, origin, signal_key)` records why a journal is a candidate, with a JSON detail. **No user data
in a signal** except for `REGISTERED`, whose key is the registration id and whose detail is the registration id only;
the user's note and name are read from the registration when an admin opens the journal. A withdrawn registration
deletes its signal.

### Registration

`POST /api/sources/register` needs a **sign-in** (session and XSRF), exactly one of ISSN, DOI (at most 300 characters)
or URL, a note of at most 500, a body of at most 8 KB (413), **at most 20 a day** per user (429) and, fix wave, **at
most 200 a day of all users together** (`garrulus.registration.daily-cap`, 429 "paused for today"): email accounts
are free and each registration is a `LIVE` task with up to a 60 s page fetch ahead of the harvest. The global count is
not locked, so parallel requests can pass it by a few. `web` makes no
outbound call: it stores the row `IDENTIFYING`, enqueues `IDENTIFY_SOURCE {"registrationId"}` at `LIVE` and answers 202.
Outcomes `NEW_CANDIDATE`, `EXISTING`, `CEASED`; reasons for no result: `DOI_UNKNOWN`, `ADDRESS_NOT_PUBLIC`,
`ADDRESS_UNKNOWN`, `PAGE_UNREACHABLE`, `NO_ISSN_FOUND` and **`LOOKUP_FAILED`** (any non-outage, non-retryable lookup
error ends `NOT_IDENTIFIED`, never stuck `IDENTIFYING`; outages defer).

- **A page offers at most 4 ISSNs.** When they hit more than one source or a non-CANDIDATE, the offer only **adds the
  signal** to the best match: **no identity widening and no fold** from a user-supplied page. A hit on a single
  candidate is an ordinary offer, which is signal-only on an existing source too (fix wave). `IDENTIFY_SOURCE` widens
  an identity only from Crossref, OpenAlex or DOAJ evidence.
- Deleting an account deletes its registrations (cascade) and, fix wave, their `REGISTERED` signals in the same
  transaction, as a withdrawal does: they no longer count as an origin in the score or propose a revival.
- An account **merge moves registrations** to the survivor before the loser is deleted; `/api/me/export` includes
  registrations with their notes. The user's status is read from the holder's current tier: `COVERED`, `CANDIDATE`,
  `DECLINED`, `CEASED`. Mails: once when a registered candidate becomes CORE/BROAD (accepted) or EXCLUDED (declined),
  never for withdrawn ones; a daily admin note (`REGISTRATIONS_WAITING`) lists the registrations still waiting, with
  the typed address and links in page titles defanged (`hxxps://`).

### SSRF design

A user-supplied URL and the hosts of discovered routes are hostile input. Layers of defence:

- **`PublicHost`** (store) is the rule: a host must resolve only to public addresses, on the ports 80, 443, 8080, 8443
  for registered addresses. Private, loopback, link-local, metadata, `::/96`, and the IANA special-purpose IPv4 ranges
  (198.18/15, 192.0.0/24, 240/4, 0/8) are refused. **NAT64 (64:ff9b::/96) and IPv4-mapped addresses are judged by their
  embedded IPv4** (refused when that is private, metadata or special); refusing the whole NAT64 prefix would block every
  fetch on a DNS64 network. `web` applies the same rule to admin-added routes.
- **`JournalPage`** (the registration fetch) uses its own Apache HttpClient with the DNS answer **pinned to the checked
  addresses** (no rebinding), follows at most 6 redirects by hand with every hop checked (3 until 2026-12-16: nature.com sends a visitor without
  cookies through its login server and back, five hops), bounds status and header
  lines (8 KB, 100 headers), accepts `text/html` only, at most 2 MB, one **60 s deadline for the whole exchange**, no
  retries. The page is scanned linearly (`PageMarkup`: first 512 KB, tags at most 4 KB, 2 s budget; else
  `LOOKUP_FAILED`), no backtracking regex on hostile input; the title is capped at 500 code points.
- **`PoliteHttp`** follows redirects itself (`Redirect.NEVER` client; at most 5, never https to http) and checks the
  start URL and **every hop with `PublicHost`**. **Trusted authorities** (exempt from the check) are exactly the
  scheme/host/port of the configured service URLs PoliteHttp fetches, plus the entries of `garrulus.http.trusted-hosts`;
  **never `garrulus.public-url`**, gnfinder or a finder service. Trust applies **only while every hop so far was
  trusted**: a public site that redirects to `http://localhost:<port>/` is refused with no request sent. Production uses
  `host:port` in `garrulus.http.trusted-hosts`; a bare host trusts every port.
- **The route gate:** `VERIFY_ROUTE` is not enqueued for a route whose source is a CANDIDATE (origin `REGISTERED` or
  `DISCOVERED`), so a hostile route host is never contacted before an admin promotes the journal; a promotion (tier to
  CORE/BROAD) and a fold into a CORE/BROAD survivor enqueue `VERIFY_ROUTE` for the PENDING routes. The Europe PMC
  probe gives a candidate's route VERIFIED, never ACTIVE (fix wave). The journal page asks before an admin activates a
  PENDING or BROKEN route (that skips `VERIFY_ROUTE`).
- **Unresolved names** (fix wave): `PoliteHttp` looks a name up once more after 2 s, in its check and at connect,
  before it reports an unknown host, so a resolver hiccup no longer breaks a route. A followed journal without an
  OpenAlex id that loses its last usable route before onboarding gets `ONBOARD_SOURCE` again at once.

### Admins and notices

- **Admin role only from an ORCID sign-in** of an iD in `GARRULUS_ADMIN_ORCIDS` (ADR-0006, amendment M6b), re-checked
  on every request; the token (`X-Admin-Token`) or an `ADMIN` session with XSRF for writes opens `/api/admin/**`.
- **`admin_notice` is the mail queue.** The indexer writes a row with a dedup key (layer failing, still
  failing after 7 days, recovered, OAI restart cap, registrations waiting); `web` claims unmailed rows (`mailed_at` set
  at the claim, at most 20 a run) and mails every verified address of an account whose ORCID iD is an admin. With no
  such address or no `spring.mail.host` the outcome is `SUPPRESSED` and is logged. This realises the spec's "web sends
  from rows not mailed yet" as notices so layer mail, the route restart cap and the registration note share one path.
  A claim without an outcome after the job's lock time (10 minutes) is claimed again (fix wave): a crash between claim
  and send no longer loses the mail (a crash after the send may repeat it). A coverage check of a day older than the
  layer's latest notice writes no notice.
- **Zero-yield rule by weekday:** a layer's zero-yield day counts for FAILING only on a day with a `DONE` run whose
  expected yield (median of that weekday over 8 weeks) is at least 3.0; quiet days are transparent and a day without
  a DONE run breaks the streak; 3 such days make FAILING; the yield-ratio rule applies from a weekly median of 14.
  Start values.
- **OAI restart cap 3:** an ONBOARDING or BACKFILL OAI pass that loses its resumption token again restarts a day later
  at most 3 times (`source_route.long_restarts`, reset by the route's last page and a passing `VERIFY_ROUTE`); the next
  loss makes the route BROKEN and writes a `ROUTE_RESTART_CAP` notice.

### Disciplines

A vocabulary `discipline` (9 codes: the OpenAlex subfields the seeding keeps, equal to `subfields.ts`) with
**crosswalks** `discipline_mapping` (OpenAlex subfield, DOAJ LCC, taxonomic group) and `replaced_by`: a retired code is
never written, a follow or filter with one resolves to its replacement. `DisciplineDeriver`: the first rule that yields
codes wins: OpenAlex subfields (share at least 0.05), DOAJ LCC (weight 0.5), then the taxonomic focus (share 0.20);
raw classifications are kept in `source_classification_raw`. **Admin override:** disciplines set by an admin
(`discipline_set_by` = ADMIN) are never touched; `releaseDisciplines` returns to the derivation. The public API adds
`/api/vocab/discipline` and `discipline` as an alias of the `subfield` filter.

### Sampling and the candidate score

`SAMPLE_SOURCE` reads the newest articles of a candidate through the finder and CLB matching (the COL dictionary
carries no classification) and stores **one aggregate row** in `source_sample`; it **never writes `work`**, mentions,
name strings or matches. Routes in order, the first with at least 5 articles of 2 years wins: Crossref by ISSN, an
**OAI route that is VERIFIED or ACTIVE only** (an unverified host is never fetched), Europe PMC, OpenAlex (budget). It
runs **once per candidate while a task is live** (the nightly selection excludes a source with a QUEUED or RUNNING
`SAMPLE_SOURCE`), skips a source sampled within **365 days** (re-sample interval) unless the payload says `force` (the
admin button), 200 a night, registered first, then never sampled, then by score.

The **candidate score** (0 to 1): `0.7 * sample + 0.3 * signals` with a sample of at least 5 articles, else
`0.5 * signals`; the signal part is the sum of repeated signals (distinct origins, Plazi articles and COL references
summed over signal keys, a registration), through a log and a cap. Weights are start values (properties).

### Ceased journals

`publication_status` ACTIVE or CEASED (reason, last issue year, successor), set by an admin or proposed from evidence.
A CEASED source is **skipped everywhere**: no layer job, no harvest, no sampling, no identification; a batch trimmed of
a ceased source while a cursor is in flight **restarts with cursor `*`** and the trimmed ids (works are upserts). Follows
of a ceased journal show a note and the successor. **Dormancy proposals** (coverage check) only for active CORE/BROAD
journals with ACTIVE status, in one indexed pass per source; an admin can dismiss. **Revival proposals:** a CEASED
journal with a **dated** sign of life newer than its status change (BLR `lastSeen`, or a REGISTERED signal); an
**EXCLUDED** one **only through a registration** of the last 90 days (a user asking again); **no PKP-only revival**
(Beacon rows are not dated against the status change). Proposals are shown and never applied.

### Crossref-only promotion

A journal without an OpenAlex id and without a PENDING, VERIFIED or ACTIVE route that an admin promotes starts a
120-day Crossref `ONBOARDING` pass (key `onboard-crossref:<id>`), whose last page onboards it; so a Crossref-only
journal is harvested without OpenAlex.

### Admin additions (2026-12-02)

Journals that OpenAlex does not list as journals (the Linzer biologische Beiträge: DataCite DOIs of the JKU library,
filed by OpenAlex under the library's repository) had no way in from the admin pages: `ADD_SOURCE` took only an
OpenAlex id, and a registration by ISSN left the ISSN as the title.

- **Add by ISSN and title.** `POST /api/admin/sources` also takes `issn` and `title`. `web` answers 409 with the journal
  that holds the ISSN; otherwise `ADD_SOURCE` offers the journal to the `CandidateRegistry` (origin `MANUAL`, signal
  key `admin`) and writes the admin's tier and title in the offer's transaction, so the `IDENTIFY_SOURCE` it queues
  never sees a foldable candidate.
- **Admin titles.** `source.title_set_by` (V4) is ADMIN for a title an admin set (PATCH `title`, or the add above);
  the seeding's `upsertSeed` keeps such a title. Identification already writes titles only over placeholders.
- **Search.** The admin journal list's `q` also finds ISSNs and OpenAlex ids.
- **Routes tab.** `GET /api/admin/routes` lists every route with its journal, and `/verify` queues `VERIFY_ROUTE`
  again (the only way back for a BROKEN route besides activating it unchecked). Routes are still added per journal.

## Consequences / known limits

- **The ISSN-L URL is undocumented** and the feature is off by default; without it print/e-ISSN pairs meet only via
  `IDENTIFY_SOURCE`. A **theoretical race** remains during the monthly table refresh (an offer looks up the ISSN-L
  before locking).
- **DNS rebinding** between `PublicHost`'s check and the JDK client's connect is possible for `PoliteHttp` (JournalPage
  pins the address). A URL equal to a configured local service authority (a dev setup) is fetched with trust, also for
  a route URL.
- **Beacon titles in many languages** pass the English and Romance keyword filter only partly; the admin view and the
  sample judge the rest.
- **COL references without container title or ISSN** are skipped.
- **About 12,000 CLB calls a night** at 200 samples (up to 60 names per candidate, unthrottled and uncached).
- **A notice before any admin exists** is `SUPPRESSED` and not mailed later; a crash after a send but before its
  outcome is written mails it again.
- Many weights, terms and thresholds are start values (above) to tune after the first real month.

## Amendment (2026-12-11): merging journals

Garrulus could hold one journal twice (garrulus.app: 350, The Journal of Antibiotics with its ISSNs and OpenAlex id, and
19749, the same title added by hand from a website). Neither the fold (a candidate without works or curation only) nor an
admin ISSN edit (409: the other journal holds the ISSN) could join them. Design: `docs/archive/specs/2026-12-11-journal-merge-design.md`;
migration V18 (`source_redirect`).

- **A task, not a web transaction.** `POST /api/admin/sources/{id}/merge {"into"}` queues `MERGE_SOURCE {"from","into"}`
  (LIVE, key `merge-source:<from>`); the indexer does the work, because the fold's moves, the identity locks and the
  follow-ups live there and a second code path in `web` would drift. `web` refuses early (400, 404, 409 for a merge of that journal already queued with another target or a target that is itself queued
  to be merged away: `into` is then the target's own queued target) but makes no outbound request; the handler checks again
  and ends DONE (WARN/INFO) on a refusal. A malformed payload (no `from` or `into`) is no refusal: it fails like any error
  (attempts, DEAD); only a journal that is gone ends DONE. A target that was merged away since the task was queued (it has a
  redirect) is replaced by its survivor and every refusal runs against that one.
- **What moves.** Under the fold's identity locks (both journals' ISSNs, ISSN-L, OpenAlex id) and the row locks in id order,
  in one transaction: the works (`work.source_id`, only moved), then `SourceFold.moveAll` (signals, lookup identifiers,
  languages, the admin ISSN lists and homepage, routes, raw rows, samples, registrations, coverage, sightings, follows
  deduplicated per user, `continued_by`, redirects that pointed at the removed journal; a route, raw classification or coverage
  row the survivor has an equal one of is dropped, not moved; a private feed token of a removed follow is kept on the
  survivor's follow of a user who follows both), the harvest state
  (`onboarded_at`, `crossref_history_at` from the survivor, else the loser; `last_harvested` the later), the redirect,
  the delete, and last the identity (`fillIdentity`, the fold's `updateIdentity`: only what the survivor lacks, so an ISSN
  its admin removed does not come back). The identity comes after the delete because `openalex_id` is unique.
  The fold shares these steps, repoints redirects and now writes a redirect from the folded candidate to its survivor too.
- **What the survivor keeps.** Title, tier, publication status, disciplines and curation. Merging into a CEASED or
  EXCLUDED journal is the admin's decision and allowed.
- **Different OpenAlex ids were refused** (the monthly seeding would bring the removed journal back); the amendment of 2026-12-11
  (aliases, below) lifts this.
- **Afterwards**, as after a fold: `VERIFY_ROUTE` for the survivor's PENDING routes when it is followed, `IDENTIFY_SOURCE`
  when it gained an ISSN (which also folds a third copy), `ONBOARD_SOURCE` when it is active, not CEASED, followed and still
  not onboarded. They are enqueued inside the merge transaction, so a crash after the commit cannot lose them. A lost deadlock defers the task one minute without an attempt, everything rolled back.
- **Redirects.** `source_redirect (from_id, to_id)`: the public journal API, its feed, the link preview (canonical and
  `og:url` of the survivor), the works filter `source` and SOURCE follows resolve a removed id to its survivor (a non-public survivor answers 404 on the public journal API, the
  source feed and the preview; the works filter and follows resolve to it without that check); chains
  (A into B, B into C) collapse because a merge repoints the redirects that pointed at the removed journal. The SPA replaces
  the address. The admin detail of a removed id is 404 `{"mergedInto"}`.
- **Tasks that name a removed journal end DONE** with an INFO (onboarding, route backfill, identification, sampling,
  link lookups, feed discovery, Europe PMC probe, route verification (a WARN: its route was dropped), every layer
  `HARVEST_*` job; `HARVEST_OPENALEX` and `HARVEST_CROSSREF` name no journal). A route job of a merged journal runs for
  its route, which keeps its id; a layer job that ends early closes its run.
- **The merge dialog warns, never blocks:** when the removed journal has an OpenAlex id the kept one lacks, or ISSNs while the kept one
  has none at all (usually keep the journal with identifiers; print/online pairs do not warn), and when the removed journal is followed but the kept one is not followed, inactive
  or CEASED (it would not be harvested or shown). It also shows each journal's works and routes.
- **Finding duplicates.** `GET /api/admin/sources/duplicates` groups journals by `JournalTitleKey` (Java over all titles,
  an admin page); the Journals page lists them ("Possible duplicates") and both add forms (ISSN and ISSN-less) warn on title blur, never refuse.

Known limits:

- **No work deduplication.** Articles that both journals held stay two works until an identifier joins them.
- **Source statistics** of the survivor (categorisation, languages) are stale until the nightly `REBUILD_STATS`.
- **No undo.** A merge cannot be reversed; the removed row, and its ids except the redirect, are gone.
- **Merges queued in a chain.** A into B and then B into C are both accepted (the reverse request, A into B while B into C
  is queued, is a 409). If B into C runs first, A into B follows B's redirect and merges A into C.
- **Two concurrent merge requests** of one journal with different targets can both answer 202 with the first task's id (the
  check and the enqueue are not one step; admin only, a seconds-wide window).
- **Crossref history** of ISSNs gained by the merge is not read unless `ROUTE_BACKFILL {"force":true}`.

## Amendment (2026-12-11): OpenAlex aliases and journals marked not duplicates

Merging the two copies of a journal that OpenAlex itself holds twice (two source ids) was refused, so those duplicates stayed.
Design: `docs/archive/specs/2026-12-11-duplicate-journals-design.md`; migration V19 (`source_openalex_alias`,
`source_distinct`).

- **The removed id becomes an alias.** `source_openalex_alias (openalex_id PK, source_id)`, cascading with the journal. A merge
  of journals with different OpenAlex ids is allowed; the removed id is recorded as an alias of the kept journal, and the removed
  journal's aliases and "not duplicates" marks move to it. The automatic fold moves them too but still never merges two journals
  with different OpenAlex ids; only `MERGE_SOURCE` does.
- **Wherever an OpenAlex source id maps to a journal or fetches its works, aliases count:** the live and sweep harvest (a batch
  holds 50 ids, a journal's own plus its aliases, a journal never split across batches; a resumed batch maps stored ids through
  aliases), onboarding, snapshot backfill, the Crossref harvest's OpenAlex lookup and the re-check. `findByOpenalexId` finds a
  journal by alias too, so the registry, the seeding and identification treat an alias as the kept journal: seeding an alias only
  writes a `SEED_TOPIC` signal (`signal_key` = the alias id), `ADD_SOURCE` of an alias acts on the kept journal, an identification
  answer equal to the journal's own alias is its own. An id is never both an alias and a `source.openalex_id` (no trigger; the
  writers find the holder first). Sampling, link lookups, the Europe PMC probe, route checks and layer health do not use aliases.
  The seeding tiers a journal that has aliases from the sum of its own id's and its aliases' counts of the run (an id the run did
  not see counts 0, and a kept journal it did not see keeps its own signal instead of getting a zero one; the sums are made before any tiering, so page order does not matter; an admin-set tier is untouched; the signals stay
  separate), so the usual OpenAlex split of one journal over an old print source and a live online source does not demote it.
  The merge, fold partners, identification, adoption and `ADD_SOURCE` lock a journal's aliases with it; the invariant rests on the
  `oa:<id>` lock every writer of an OpenAlex id takes.
- **The alias pass.** When the kept journal is followed (CORE/BROAD, active, not CEASED) and already onboarded, the merge enqueues
  `ONBOARD_SOURCE {"sourceId","alias"}` (BACKFILL, key `onboard-alias:<alias OpenAlex id>`, plus `:<pos>` on continuations, in the merge transaction): the alias's last 120 days
  are read and filed under the kept journal, without touching `onboarded_at`. When both journals had ids and the kept one was not
  onboarded, its `onboarded_at` is not taken from the removed one, and its normal onboarding reads `<id>|<aliases>`, frozen
  in the continuation payload (`"ids"`) so a merge landing mid-pagination cannot change the filter under a cursor; at its last page it
  queues an alias pass for any alias that came meanwhile (it marks the journal onboarded first, then reads the aliases, so an overlapping merge is never lost).
- **Not duplicates.** `source_distinct (a, b)` with a < b, cascading. `POST /api/admin/sources/duplicates/dismiss` and `/undismiss`
  take `{"ids":[…]}` (2 to 20 existing ids) and mark or unmark every pair; `GET .../duplicates` leaves out groups in which every pair of
  journals is marked, `?dismissed=true` lists them, `?title=` ignores the marks. A journal that joins a group makes new unmarked pairs and
  brings it back. The Journals page has "Not duplicates", "Show dismissed" and "Undo".
- **Adding warns.** `POST /api/admin/sources` with an ISSN answers 202 `{"id","similar":[{id,title,tier}]}` (journals with the same
  title key; nothing is refused) and the form says "Queued. Journals with the same title: …" (the list is read before the task is queued).
- **Admin only.** The source detail has `aliases`, the admin `q` finds an alias; no public API change.

## Amendment (2026-12-12): calibrated candidate proposals, sample titles, bulk triage

7,560 candidates (2026-12-12) are too many to judge one by one, and the candidate score does not separate them (90%
under 0.17). A candidate is never harvested, so a weak one left a candidate costs nothing; the task is finding the few
hundred worth following.

- **Calibration against the followed journals.** `SAMPLE_SOURCE` also samples active CORE and BROAD journals (only a
  candidate gets a score; EXCLUDED and CEASED journals are skipped), with exactly a candidate's method. The admin task
  `SAMPLE_FOLLOWED {"limit":200}` queues it for that many random followed journals without a sample of the last 365 days.
  `GET /api/admin/sources/sample-stats` gives per tier (CORE, BROAD, CANDIDATE) the percentiles of names per article of
  the newest samples of at least 5 articles and how many reach the CORE act share, with the thresholds and the candidates
  by proposal; the Journals page shows it as "Sample calibration". On 2026-12-12, from samples taken before promotion
  (236 CORE, 95 BROAD; not random), the CORE median was 1.45 names per article and the BROAD median 0.65, the candidates'.
- **Candidate proposals** (never applied, like PROMOTE/DEMOTE): from the newest sample of at least
  `candidate-min-articles` (5) articles: `CORE` with at least `candidate-core-names` (5) names per article or an act share
  of at least `candidate-core-act-share` (0.10), else `BROAD` from `candidate-broad-names` (2), else `EXCLUDE` under
  `candidate-exclude-names` (0.2) with no act (properties `garrulus.admin.proposals.*` of `web`, start values to set
  again from the random calibration sample). They share `proposal` with PROMOTE/DEMOTE; the list filters by value.
- **Thresholds set from the random sample (2026-12-13).** After `SAMPLE_FOLLOWED` and forced re-samples, newest samples
  of at least 5 articles: 266 CORE (names per article p25 0.70, p50 1.50, p75 3.15, p90 4.84), 217 BROAD (0.50, 1.05,
  2.15, 3.19) and 3,391 candidates (0.15, 0.50, 1.20, 1.95). The start values would have proposed CORE for 23% of the
  CORE journals, at least BROAD for 43% of them and 29% of the BROAD ones, and EXCLUDE for about 10% of both. Now:
  `candidate-core-names` 3 and `candidate-core-act-share` 0.05 (an act is a serious taxonomic publication: with samples
  of up to 20 articles, one act makes a candidate CORE; 42% of CORE, 19% of BROAD, 153 candidates), `candidate-broad-names`
  1 (66% of CORE and 53% of BROAD pass; 1,055 candidates at least BROAD), `candidate-exclude-names` 0.1 (5% of CORE and 6%
  of BROAD would be excluded; 647 candidates).
- **Titles.** `source_sample.titles` (V25) keeps the sample's article titles with the names found in each and whether it
  had an act (`[{"title","names","act"}]`, up to 20, cleaned, at most 300 characters): titles only, as metadata. They
  show the articles of another journal behind an ISSN (a humanities journal with 40% beetle acts) at a glance.
- **Bulk triage.** The Journals page ticks rows (or a whole page) and sets their tier (CORE, BROAD, EXCLUDED) after one
  confirmation, one `PATCH` per journal in turn, so a promotion onboards as a single one does; failures are listed.
- **All of a filter (2026-12-13).** A filter of 1,000 candidates proposed BROAD should not take 20 pages of ticking:
  with no row ticked, "Make core", "Make broad" and "Exclude" act on every journal of the filter (`POST
  /api/admin/sources/bulk-tier`, at most 5000). The server applies the PATCH's tier change to each journal in its own
  transaction, after collecting the ids (a change moves journals out of the filter). The admin confirms the number shown,
  and the server refuses (409, nothing changed) when the filter holds another number by then, so a journal that entered
  the filter after the page was read is never changed unseen.
- **One rule for followed journals (2026-12-13).** PROMOTE and DEMOTE had their own start values (PROMOTE a BROAD
  journal with an act rate of 0.10 and 5 names per work; DEMOTE a CORE one under 0.02 and 1, a BROAD one under 0.5),
  which flagged 53 and 132 journals. They now use the candidates' thresholds on the categorisation's figures: PROMOTE a
  BROAD journal with 3 names per work or an act rate of 0.05, DEMOTE a CORE one with neither, and a BROAD one under 1
  name per work without that act rate (the properties `promote-*` and `demote-*` are gone). The figures count every name
  outside the references, full text included, where a sample counts a title and an abstract, so they run higher: on
  2026-12-13 the rule would PROMOTE 471 of the 1,588 BROAD journals with figures, DEMOTE 29 of the 237 CORE ones and 365
  BROAD ones; the admin decides, as for candidates.
- **Evidence of PROMOTE and DEMOTE.** The list and detail carry the categorisation's `nameDensity` and `actRate`, which
  those proposals are made from, so a proposal on a journal without a sample is no longer unexplained.

## Amendment (2026-12-13): following and levels

Spec `docs/archive/specs/2026-12-13-journal-levels-design.md`. The text above stays as history; this replaces it.

- **Why.** The tier `CORE`/`BROAD` and the journal type `TAXONOMIC`/`GENERAL` meant nearly the same thing and blurred: the
  paid TEI route ran only for CORE, a CORE journal was TAXONOMIC by definition, BROAD behaved like CORE otherwise, and the
  admin proposals built on them (PROMOTE, DEMOTE, candidate CORE/BROAD) could not be explained to anyone, least of all from
  figures that counted full text in the index and a title and abstract in a sample.
- **Following.** `source.tier` is only the follow state: `FOLLOWED`, `CANDIDATE`, `EXCLUDED` (V26 rewrote `CORE` and `BROAD`
  to `FOLLOWED`, in `source_registration.tier_at_identification` too, and removed `tier` from the follows' filters). It is
  the only thing that decides harvesting. The seeding makes a journal that passes either topic rule `FOLLOWED`, else
  `CANDIDATE`.
- **The level** describes a journal and is measured, not set by the tier: `TAXONOMIC` (acts in at least 5% of works),
  `SPECIES` (at least 1 species-level name per work), `BROAD` (at least 0.2), else `NONE`, the first rule met. Species-level
  names are the finder's `BINOMIAL`, `TRINOMIAL` and `ABBREVIATED` kinds; names and acts count only in the title or abstract
  outside the references, so the index and a sample of titles and abstracts measure the same thing. A followed journal with
  at least 20 indexed works of the last 3 years is measured from the index by `CATEGORISE_SOURCES`; a candidate, and a
  followed journal under 20, from the newest sample of at least 5 articles (`SAMPLE_SOURCE`, which now also reads
  `species_per_article`). The thresholds are `garrulus.levels.*` of the indexer. Not measured: the level stays as it was.
  An admin can pin a level (`level_set_by` ADMIN): the figures are still stored, the level is never overwritten until the
  pin is released. V27 added the columns, V28 dropped `journal_type`, `name_density` and `act_rate` and the follows'
  `journalType` filter.
- **Proposals** come from the level and replace PROMOTE, DEMOTE and the candidate CORE/BROAD/EXCLUDE: a candidate with a
  level `FOLLOW`, a candidate measured `NONE` `EXCLUDE`, a followed journal measured `NONE` `UNFOLLOW`. They are never
  applied. The `garrulus.admin.proposals.candidate-*` properties are gone; the calibration shows per follow state the
  percentiles of species per article and the share with acts, so the thresholds can be checked.
- **Public.** A repeatable exact `level` filter and facet replaces `tier` and `journalType` on works, journals, feeds and
  follows (no compatibility: the site was not advertised). The paid OpenAlex TEI route runs for followed journals of level
  `TAXONOMIC`.
- **Sampling.** The nightly `SampleScheduler` also samples followed journals under 20 indexed works, after the registered
  candidates; `SAMPLE_FOLLOWED` takes `"tier":"FOLLOWED"|"CANDIDATE"`; a sample without a species count counts as missing,
  one with no articles never does.

## Amendment (2026-12-14): Broad on names of any rank

The first levels counted only species-level names for `BROAD` (0.2 per work). That dropped journals that name genera and
families but few species, above all palaeontology, where most names are genera. Markus chose to go back to the earlier
measure: `BROAD` is at least 0.1 names of any rank but OTU per work (`garrulus.levels.broad-names`, 0.1), in the title or
abstract outside the references, the same places as the species count. `TAXONOMIC` (acts in at least 5% of works) and
`SPECIES` (at least 1.0 species-level name per work) are unchanged and still checked first. The index figure is
`source.names_per_work` (V30); a sample already stored `names_per_article`. So that the change reaches journals measured
from a sample without sampling them again, `CATEGORISE_SOURCES` now also works out every `SAMPLE`-based level from that
journal's newest usable sample (enough articles, both figures), after the index levels. A pinned level stays; its figures
are updated.
