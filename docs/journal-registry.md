# Journal registry

ISSN-L, discovery, sampling, identification, ceased journals and disciplines (M6b, ADR-0009).

## ISSN-L and discovery

- `indexer` ISSN-L and the candidate registry (M6b, Task 5): `REFRESH_ISSNL` (`{}`) streams the ISSN IC zip
  (`garrulus.discovery.issnl.url`, env `GARRULUS_DISCOVERY_ISSNL_URL`, default
  `https://www.issn.org/wp-content/uploads/2014/03/issnltables.zip`, 27 MB, `…_READ_TIMEOUT` 5m) into `issn_link` in one
  transaction (COPY into a temp table, then upsert). The table is the entry whose header starts `ISSN<TAB>ISSN-L`, whatever
  its name (since 2026-12-10 the zip holds a readme `ISSN_ISSN-L_table.<date>.txt`, `<date>.ISSN-to-ISSN-L.txt` and the
  reverse table), columns after the second (a register code) are ignored; a zip without it or a table without a valid row
  is a WARN and keeps the table. **Off by default** (`garrulus.discovery.issnl.enabled`, env `GARRULUS_DISCOVERY_ISSNL_ENABLED`, false):
  the scheduler enqueues nothing and a task that runs anyway ends DONE without a call. The zip URL is the
  file the ISSN IC's "on demand" form serves (undocumented); Markus confirmed its use on 2026-12-10, and garrulus.app sets
  `GARRULUS_DISCOVERY_ISSNL_ENABLED=true` (monthly with discovery; once by hand with `REFRESH_ISSNL {}` after the switch). Without the table the `CandidateRegistry` still works and matches by plain ISSN, then OpenAlex id.
- `indexer` `DISCOVER_SOURCES` (`{"origin":"DOAJ"|"PKP_BEACON"|"PLAZI"|"COL_REFERENCES"|"BLR"|"FEED",…position}`, M6b Tasks 7 and 8; continuation key
  `discover:<origin>:<sha12 of the payload>` at the task's priority; offers to the `CandidateRegistry` go in at
  `BACKGROUND`): nothing is harvested, a discovered journal is a `CANDIDATE` until an admin promotes it. Each origin's switch
  `garrulus.discovery.<origin, lower case, hyphens>.enabled` (default true) is read on every run: a disabled origin
  ends DONE with an INFO and no call. An outage defers the task without an attempt. **DOAJ**: one page of 100 per task
  over `garrulus.discovery.doaj.lcc-codes` (env `GARRULUS_DISCOVERY_DOAJ_LCC_CODES`, comma-separated, blank =
  `QL1-991,QK1-989,QH1-278.5,QR1-502,QH540-549.5,QE701-760`, about 600 journals; Biology (General) QH301-705.5 has 482
  and is left out), position `{"code","page"}`; signal detail `{"doajId","lcc":[…]}`, raw `DOAJ_LCC` rows. **PKP Beacon**
  (one task): streams `garrulus.discovery.pkp-beacon.url` (env `GARRULUS_DISCOVERY_PKP_BEACON_URL`, default
  `https://dataverse.harvard.edu/api/access/datafile/14084919`, `beacon.tab` of doi:10.7910/DVN/OCZNVY v7, CC0, 32 MB,
  `…_READ_TIMEOUT` 5m), replaces `pkp_beacon` with every row that has an ISSN (COPY, one transaction: a broken download
  changes nothing), then offers the rows that pass the filter with a PENDING `OAI` route hint `{"base","set","prefix":
  "oai_dc","issns"}` and signal detail `{"context","records2025","oaiUrl"}`. Filter: a topic term at a word start of the
  accent-folded lower-cased context name (`garrulus.discovery.pkp-beacon.include`, comma-separated, blank = built-in
  zoolog, taxonom, entomolog, botan, mycolog, fauna, flora, natural history, museum, ... museu, museo), none of
  `….exclude` (blank = museolog, museum studies, veterinar, medic, pharmac), endpoint not unresponsive, and
  `records2025 >= 5` or a last OAI response within 365 days (a zero count alone never excludes: Zootaxa reports 0).
- `indexer` discovery from titles and BLR (M6b Task 8), all offers at `BACKGROUND`, a signal per journal (`signal_key` empty,
  or the title key for a journal found through a title). **Titles** (Plazi, COL references) are kept in `discovery_title`
  (`origin`, `title_key` = `JournalTitleKey`, `refs`, `datasets`, `detail`, `resolved_issns`, `resolved_at`) and phase 2
  (`{"origin","resolve":true,"after":key}`, 100 rows per task) asks Crossref `/journals?query=` (5 items) and takes the
  first whose title key equals the row's: found → offer with the row's detail; else only `resolved_at` is set, and a row is
  looked at again after 180 days. **Plazi** (`PLAZI`, phase 1 `{}`): `garrulus.discovery.plazi.base-url` (default
  `https://tb.plazi.org/GgServer/srsStats/stats`, 1 s per request) for the current year and the two before, summed per
  journal label (labels without a letter such as "183" skipped), `plazi.min-articles` (3) articles, detail
  `{"treatments","articles","label"}`. **COL references** (`COL_REFERENCES`, phase 1 `{}`): streams
  `garrulus.finder.xr-zip-url` (read timeout `garrulus.finder.xr-zip-read-timeout`, outages as `BUILD_DICTIONARY`),
  reads `Reference.tsv|txt|csv` (headers with or without `col:`), groups by normalised `issn` else by title key of
  `containerTitle`; groups with `col-references.min-references` (10) references: ISSN groups are offered at once, title
  groups (the `col-references.max-titles` = 2000 largest) go to `discovery_title`; detail `{"references","datasets","title"}`.
  **BLR** (`BLR`, one task, no call): `layer_unmatched` DOIs of the last 12 months by ISSN, `blr.min-dois` (2) or more
  offered, detail `{"dois","lastSeen","example"}`; `lastSeen` (newest first sighting) is the dated evidence of life.
  Switches `garrulus.discovery.<plazi|col-references|blr|feed>.enabled` (default true; `FEED` is described in feeds.md, "Publisher feeds"). `DiscoveryScheduler`
  (`garrulus.discovery.cron`, default `0 15 1 1 * *` UTC, behind `garrulus.harvest.enabled`) enqueues per month
  `DISCOVER_SOURCES` for each enabled origin of `DOAJ,PKP_BEACON,PLAZI,COL_REFERENCES,BLR,FEED` (key `discover:<o>:<yyyy-mm>`)
  and `REFRESH_ISSNL` (key `issnl:<yyyy-mm>`) only when `garrulus.discovery.issnl.enabled` is true (default false); a
  disabled origin enqueues nothing. The OpenAlex seeding (`SEED_SOURCES`, origin `SEED_TOPIC`) stays on its own cron; it now
  writes a `SEED_TOPIC` signal `{"taxonomyWorks","broadWorks","totalWorks"}`, adopts an ISSN-only candidate (sets its OpenAlex
  id) instead of adding a second row, and never re-tiers a CEASED source.

## Sampling and score

- `indexer` candidate sampling and score (M6b Task 10). `SAMPLE_SOURCE` (`{"sourceId":n}`, BACKFILL, key `sample:<id>:<yyyy-mm-dd>`;
  skipped for a CEASED or EXCLUDED source; handler off without a finder) reads the newest articles of a candidate (or of a
  followed journal, for calibration: no score) and stores **one aggregate row** in `source_sample` (`route`, `articles`,
  `with_abstract`, `names_per_article` = distinct non-OTU names per article, `species_per_article` (V27) = distinct species-level names
  (`BINOMIAL`, `TRINOMIAL`, `ABBREVIATED`) per article, `act_share`, `taxgroups` = shares of the 5
  biggest groups of up to 60 names matched in the current release through `ClbClient` + `TaxGroups`, and since V25
  `titles` = `[{"title","names","act"}]` of the articles, newest first, `TitleText.clean`ed, at most 300 characters); the
  articles are otherwise transient and nothing goes to `work`, `mention`, `name_string` or `name_match`.
  `SAMPLE_FOLLOWED` (`{"tier":"FOLLOWED"|"CANDIDATE","limit":200}`, `tier` default FOLLOWED, any other value fails the task;
  admin only, `limit` at most 5000, no continuation) queues `SAMPLE_SOURCE` at its own priority (key `sample:<id>:followed`)
  for that many random active, not ceased journals of that tier, whatever their number of works, that are due and have no
  task queued. Due: no sample of the last 365 days, or a newest sample that has articles but no `species_per_article`
  (taken before levels, so it counts as missing; a sample with no articles at all is never due again for that): the
  calibration and the level of journals the index cannot measure (ADR-0009 amendments 2026-12-12 and 2026-12-13). Queue it
  at `BACKGROUND` (ahead of the history) or `REPROCESS`, never `LIVE`: `SAMPLE_SOURCE` has no type limit. Routes in order, the first with at least 5 articles of the last 2 years (HTML: of the first year on) **that have an abstract** wins (at most 20, newest
  first; many publishers give Crossref no abstracts, and bare titles score a journal too low; with none, the route with the most
  abstracts among those with at least 5 articles is kept, else the one with most articles): Crossref by ISSN (`filter=issn:…,from-pub-date:…,type:journal-article`,
  `sort=published&order=desc`), an OAI route of the source (status VERIFIED or ACTIVE: **an unverified (or BROKEN, PAUSED) route's host is
  never fetched**; at most 3 pages from 2 years ago), Europe PMC by ISSN (`FIRST_PDATE`, `P_PDATE_D desc`), OpenAlex by source id
  (through the budget; a spent budget defers), and last an HTML route (`HtmlLayer.sample`, a VERIFIED or ACTIVE route of
  any adapter, **a PENDING one is never read**): its newest 5 articles dated `garrulus.first-year` (2000) or later,
  however old (no two-year window: the series are irregular; at most 5 issue pages are read, newest first, and 3 spare
  entries are asked for), read through its site adapter. The text of an article is its abstract when the site gives one,
  else the text of its PDF, fetched **transiently** (`GrobidSamplePdfText`: never stored, no `work_pdf` row, no TEI, no
  work; counted under the PDF route's daily cap, `PDF` or `PDF_HOST:<key>`, a spent cap defers the task to the next UTC day;
  excluded hosts, TDM reservations, skipped hosts and robots.txt are respected, zobodat.at only with
  `garrulus.zobodat.enabled`): GROBID's abstract when it found one, else the first 3,000 characters of the body, either cut
  at a word boundary at or below 3,000, so a PDF weighs about as much as an abstract and scores and levels keep one scale.
  A PDF whose host's in-flight slot is busy (3 s) is left out and the next newest article takes its place; when that leaves
  fewer than 5 the task is deferred 30 minutes (a poor sample would stand for 365 days): `SAMPLE_SOURCE` ends and queues
  its successor at the retry time (same priority, payload `"busy":n`, key `sample:<id>:busy:<n>`). After 3 such
  deferrals the articles read are stored as the sample, smaller as it is (a busy host never keeps a journal from being
  measured, nor retries for ever); none read even then is "not measured" (below). A PDF that is no PDF, too large,
  unreadable or whose host's TDMRep file fails for good counts as an article with its title only (that item, not the route).
  **Not measured, no row:** when no route reached 5 articles and the journal has an HTML route of its own that is still
  PENDING (not verified yet; one found by registration or discovery waits for the promotion and does not count), or whose
  adapter is switched off (`garrulus.zobodat.enabled` off for ZOBODAT: no request, no error, and no deferral, which would
  retry forever), or articles without abstracts while no PDF text can be had (no GROBID configured, the PDF route off, a
  GROBID whose version request fails for good), `SampleFetcher.fetch` returns a "not measured" outcome and `SAMPLE_SOURCE`
  stores **no `source_sample` row** (and does not rescore; a stored row, even an empty one, would keep it from being
  sampled for 365 days and bare titles would be scored on another scale). Instead it sets `source.sample_unmeasured_until`
  to 14 days on (V36): the nightly scheduler (`dueForSampling`, `dueOfTier`) skips the journal until then rather than
  trying every night, and a stored sample clears it. A task queued by hand still samples at once.
  `with_abstract` counts the articles that have text, which for an HTML route includes PDF text. A finder that is not ready or down, CLB, or any route that is down defers 30
  minutes without an attempt. The score (`CandidateScore`, 0 to 1; weights `garrulus.candidates.score.*`, properties
  only: see `application.yml`) is `0.7 * sample + 0.3 * signals` with a sample of at least 5 articles, else `0.5 * signals`;
  signals count distinct origins, Plazi `articles` and COL `references` (**summed over all signal keys** of a source), and a
  registration. `CandidateScorer.rescoreAll` recomputes every active CANDIDATE and writes only changed scores. `SampleScheduler`
  (`garrulus.candidates.sample-cron`, default `0 30 1 * * *` UTC, env `GARRULUS_CANDIDATES_SAMPLE_CRON`; behind
  `garrulus.harvest.enabled` and `garrulus.candidates.sampling.enabled`, env `GARRULUS_CANDIDATES_SAMPLING_ENABLED`,
  default true): rescoring, then `SAMPLE_SOURCE` (never for a source that already has a QUEUED or RUNNING one; the handler skips a source sampled within 365 days unless `"force":true`) for up to `garrulus.candidates.sample-per-night` (200, env
  `GARRULUS_CANDIDATES_SAMPLE_PER_NIGHT`) active, not ceased candidates and followed journals with fewer than
  `garrulus.levels.min-works` recent indexed works (their level comes from a sample), due as above (`dueForSampling`):
  registered candidates first, then followed journals, then never sampled, then by score descending.

## Identification

- `indexer` `IDENTIFY_SOURCE` (`{"sourceId":n}`, M6b Task 6; queued by the registry for every new candidate, key
  `identify:s<n>`): completes the source step by step, each written at once: ISSN-L and siblings from `issn_link`;
  Crossref `/journals/{issn}` (ISSNs, the title while it is still an ISSN, a missing publisher); OpenAlex by id or
  `/sources/issn:` (id, ISSN-L, ISSNs, country, host, OA flags, raw subfields/topics; a spent budget skips the step);
  DOAJ (`GARRULUS_DOAJ_BASE_URL`, default `https://doaj.org/api/v4`; switch `garrulus.discovery.doaj.enabled`,
  env `GARRULUS_DISCOVERY_DOAJ_ENABLED`, true: its ISSNs, `in_doaj` (DOAJ alone sets it while switched on), raw
  `DOAJ_LCC`, `doaj_discontinued`, `successor_issns`, a missing country); a PKP Beacon row of its ISSNs gives a PENDING
  OAI route (`VERIFY_ROUTE` only for a followed source) unless an OAI route with that base and set exists; then `PROBE_EUROPEPMC` and the derived
  disciplines. A CEASED or deleted source is skipped; an outage defers the whole task. After every identity write
  (locked transaction) any other source sharing an ISSN, the ISSN-L or the OpenAlex id is a duplicate (`SourceFold`):
  the loser is chosen by foldability, not by age: only a `CANDIDATE` without works, without an `ACTIVE` route that has
  harvested (`last_ok`/`onboarded_at`), without admin curation (`tier_set_by`/`discipline_set_by` ADMIN) and without a
  different OpenAlex id folds (ISSNs, OpenAlex id, signals, routes, raw rows, samples, registrations, follows move;
  duplicates dropped; the loser is deleted). So a candidate folds into a followed, curated or EXCLUDED partner whatever
  the ids, and of two foldable candidates the younger into the older; when neither may fold, WARN and both stay (a held
  OpenAlex id is then not written, nor that OpenAlex answer's ISSNs). The fold's delete only removes a candidate without
  admin curation (a concurrent promotion wins; the fold's transaction fails and the task retries), and a registration
  that lands on an EXCLUDED journal counts as a direct hit (no "declined" mail). Folding runs to a fixpoint (the
  survivor's grown keys are scanned again); when the identified source is folded away, the remaining steps (DOAJ,
  Beacon, Europe PMC probe) run for the survivor, and stop when it is CEASED. `CandidateRegistry.offer` folds the same
  way after it adds keys to an existing source and names the survivor; seeding and `ADD_SOURCE` write through
  `SeedUpsert` (locked find by OpenAlex id, adoption of an ISSN-only candidate, upsert, the tier, fold). Only a lost
  database deadlock (SQLState 40P01) in identify, offer or a seed write defers the task by one minute without an
  attempt; a lock timeout uses attempts. Only offers with identity evidence (`Candidate.evidence`: DOAJ discovery, a
  title resolved by Crossref) widen a known source's ISSNs; PKP Beacon, COL ISSN groups, BLR and registrations only add
  their signal there (a PKP Beacon offer also adds its OAI route to a known live journal: PENDING, `VERIFY_ROUTE` at
  once only when followed). `Issn.normalise` rejects the placeholder `0000-0000`. Stored ISSNs are upper case in the
  hyphenated form, so ISSN lookups use the indexes.
- `indexer` `IDENTIFY_SOURCE {"registrationId":n}` (M6b Task 9; enqueued by `web` at `LIVE`, key `identify:r<n>`): a
  no-op unless the registration is `IDENTIFYING`. ISSN as given; DOI: Crossref's work (ISSNs, container title,
  publisher), else OpenAlex's source of the work, else `DOI_UNKNOWN`; URL: `JournalPage` reads the page only from public
  hosts on the ports 80/443/8080/8443 (`PublicHost` in `store`, the rule `RouteConfigCheck` uses too): its own Apache
  HttpClient with the DNS answer pinned to the checked addresses (no rebinding), redirects by hand (at most 3, every hop
  checked), status/header lines ≤ 8 KB and ≤ 100 headers, `text/html` only, at most 2 MB, one 60 s deadline for the
  whole fetch (a timer cancels it); no retries. The page is read by a linear scanner (`PageMarkup`: first 512 KB, tags
  ≤ 4 KB, 2 s budget, else `LOOKUP_FAILED`). ISSNs (at most 4) from `citation_issn`/`prism.issn`/`prism.eissn`/
  `dc.identifier` metas, else the first 3 in the text, else a Magtech path `/CN|EN/<ISSN>/`; title (≤ 500 code points)
  from `citation_journal_title`, else `og:site_name`, but on a page below the site's root `og:title` first (without
  generic parts such as "Home" and the site's own name: `og:site_name` there often names the platform, "Nature" on
  `www.nature.com/npjsoilecol/`); "Powered by Beijing Magtech" or the Magtech path gives a `MAGTECH`
  route hint `{"site","issn"}`, an OJS generator meta an `OAI` hint on `<journal>/oai`; the page's feed link adds a `FEED` hint `{"url"}` (the OJS gateway `/rss`, else the first `rel=alternate` feed; only a feed on the page's own host, case and `www.` ignored, never on an excluded host or a trusted authority (R12); never a WordPress `/feed/` or `?feed=` query feed), so a registration can carry several hints, all stored PENDING and fetched by nothing before the promotion. Reasons: `DOI_UNKNOWN`,
  `ADDRESS_NOT_PUBLIC`, `ADDRESS_UNKNOWN`, `PAGE_UNREACHABLE`, `NO_ISSN_FOUND`, `LOOKUP_FAILED` (any non-outage lookup
  error; state `NOT_IDENTIFIED`). Else an offer (origin `REGISTERED`, signal key = registration id, detail
  `{"registrationId":n}`, at `LIVE`): outcome `NEW_CANDIDATE`, `EXISTING` or `CEASED`, `tier_at_identification` recorded.
  A page's ISSNs that hit more than one source or a non-CANDIDATE only add the signal to the best match (no identity
  widening, no fold). Crossref/OpenAlex outages and a spent OpenAlex budget defer.
- `indexer` routes found by registration or discovery (origin `REGISTERED`/`DISCOVERED`) stay `PENDING` and get no
  `VERIFY_ROUTE` (it skips them) until their journal is FOLLOWED; a promotion to it (admin PATCH in `web`, `ADD_SOURCE`,
  the seeding) enqueues `VERIFY_ROUTE` for the source's PENDING routes. The exception is the ZOBODAT route (origin `SEED`,
  not a found origin, so `VERIFY_ROUTE` does not skip it): `ZOBODAT_SERIES` queues `VERIFY_ROUTE` at `BACKGROUND` for a
  new route of a FOLLOWED **or CANDIDATE** journal, so that a candidate's route is VERIFIED and its sampling can read it
  (one request for the series page, one for the newest volume). A VERIFIED route of a candidate is not harvested: the
  nightly rollout takes VERIFIED routes of FOLLOWED journals only, and the promotion leaves a VERIFIED route as it is.

## Ceased journals and disciplines

- `indexer` ceased journals and disciplines (M6b Tasks 2 and 11, ADR-0009). `source.publication_status` ACTIVE or CEASED
  (`ceased_reason` STOPPED, TITLE_CHANGE, MERGED, UNKNOWN; `last_issue_year`, `continued_by`; set through the admin PATCH).
  A CEASED journal is skipped by every layer job, the harvests, sampling and identification; a batch trimmed of it while a
  cursor is in flight restarts with cursor `*`. Dormancy proposals (coverage check, `dormant_since`/`dormant_evidence`,
  active followed only) and revival proposals are shown in the admin list, never applied. Disciplines: vocabulary
  `discipline` (9 codes, `replaced_by` for retired ones) with crosswalks `discipline_mapping` (`OPENALEX_SUBFIELD`,
  `DOAJ_LCC`, `TAXGROUP`); `DisciplineService` derives them from `source_classification_raw` (first rule wins: OpenAlex
  subfields, DOAJ LCC, taxonomic focus) unless an admin set them (`discipline_set_by`). Seeding (`SourceSeeder.tierFor`)
  makes a journal that passes either topic rule `FOLLOWED` (it sets no level), else `CANDIDATE`; thresholds
  `garrulus.seed.{core-min-works=20, core-min-share=0.30, broad-min-works=30, broad-min-share=0.50,
  candidate-min-works=10}` (env `GARRULUS_SEED_*`; the names are history: the first is the taxonomy-topic rule, the second
  the wider biodiversity-topic rule).

## Collections by website domain

- `indexer` `REBUILD_COLLECTIONS` (`RebuildCollectionsHandler`, payload `{}`, BACKGROUND): enqueued by `REBUILD_STATS` (dedup
  `collections:rebuild:<UTC date>`, the key of the admin's too) and by the admin collections API. The domain of a journal is
  `Domains.of(source.host)`, the public suffix plus one label from the list bundled with crawler-commons (`link.springer.com`
  gives `springer.com`; null for no host, an IP or an unknown suffix). A domain with at least 3 public journals (active,
  FOLLOWED) and no DOMAIN collection gets one: slug the domain with dots as hyphens (`springer-com`, `-domain` appended when
  another collection has that slug; a domain whose slug is over 40 characters or no slug is skipped with a warning), title the
  domain, description "Journals whose website is on <domain>". Every DOMAIN collection's members (origin `DOMAIN`) become all
  journals of its domain, public or not, also when that is none: it is never deleted, and an admin's title and description
  stay (`title_set_by_admin`; a title not set by an admin is put back to the domain). Every CURATED collection with rules gets
  the journals whose host is a rule domain or below it as members of origin `RULE`; `ADMIN` and `ZOBODAT` members stay. A
  journal in `collection_exclusion` is never added. One transaction under `pg_advisory_xact_lock`, so two tasks claimed at
  once run one after the other; a repeat changes nothing.

## ZOBODAT series

- `indexer` `ZOBODAT_SERIES` (`ZobodatSeriesHandler`, BACKGROUND, payload `{"cursor":<series id or null>,"since":<ISO instant>}`;
  `docs/archive/specs/2026-12-18-zobodat-route-design.md`, section 4): the weekly read of ZOBODAT's publication series
  (`ZobodatScheduler`, `garrulus.zobodat.series-cron` default `0 0 3 * * SUN`, behind `garrulus.harvest.enabled` and
  `garrulus.zobodat.enabled`; `ZobodatPages` parses the pages). The handler is not `enabled()` while the switch is off, so the
  tasks wait and nothing is requested. A chain of tasks: the one without a cursor (dedup `zobodat-series:start`, also queued by
  an admin) reads `publikation_series.php` under `garrulus.zobodat.base-url`, stores every listed series in `zobodat_series`
  (V36: `series_id`, title, ISSNs, homepage, `volumes` jsonb newest first, `newest_year`, `oldest_year`, `source_id`,
  `outcome`, `cease_proposed`, `first_seen`, `last_seen` = the index run, `read_at`, `last_changed`) and queues the walk;
  every later task reads the next series by id that this run listed (`publikation_series.php?id=N`, one series and its further
  volume pages per task, dedup `zobodat-series:<run>:<id>`) and queues the next. Further pages (`volumes_p=2`, 100 volumes
  each) are read only while the last volume of the page is not before `garrulus.first-year` (2000), so `oldest_year` is the
  oldest year seen. A series the index stops listing keeps its row and is not read; a 404/410 page is `GONE` and the run goes
  on. Any other failure retries the task; on its last attempt (`garrulus.indexer.max-attempts`) or for an error no retry can
  cure, the failure is kept in `zobodat_series.error` (cleared by the next good read) and the walk goes on with the next series,
  so one broken series never stops the run. One run at a time and every page read once: `since` is the start task's creation
  time, so a start task delivered again finds its run stored (`last_seen = since`) and does nothing, a start does nothing
  while another `ZOBODAT_SERIES` task is live, and a walk task skips a series already read in its run (`read_at >= since`)
  and only queues the next; the series and the first walk task are stored in one transaction.
- Mapping to a journal, first rule wins (`outcome`): `ISSN` (`SourceIdentity.findAll`: ISSN-L through the sibling ISSNs, else
  plain ISSN, lowest id; the identity locks are taken); `SERIES` (the series id is mapped already); `TITLE` (the
  `JournalTitleKey` of the title matches exactly one journal of any tier); else a journal is created (`NEW`): origin
  `ZOBODAT`, CANDIDATE, the series' ISSNs and homepage (`URL:` of the header) if any; when the newest volume is before the
  first year it is created CEASED, reason UNKNOWN, `last_issue_year` the newest year (`status_set_by` stays empty: the job,
  not an admin, decided). A series with no volume gets no journal (`NO_VOLUMES`; one mapped before keeps its journal). An
  existing journal is never re-tiered, ceased or changed: when its ZOBODAT series all end before the first year
  (`cease_proposed`) and it is ACTIVE, the admin list shows the proposal `CEASE` (`proposal=CEASE`, counted in
  `sample-stats`), never applied. A journal merge moves `zobodat_series.source_id` to the survivor (`moveToHolder`); deleting a
  journal detaches its series.
- Collection and route: every mapped or created journal joins the curated collection `zobodat` (title "ZOBODAT", homepage
  `https://www.zobodat.at/`, created by the job when missing and never edited again; member origin `ZOBODAT`; a journal the
  collection excludes is not added again). A series with a volume since the first year gets the route
  `{"adapter":"zobodat","series":N}` on its journal (layer HTML, origin SEED, PENDING; `insertIfAbsent`, so a rerun adds
  nothing) and, for a new route of a FOLLOWED or CANDIDATE journal, `VERIFY_ROUTE` at BACKGROUND (a candidate's VERIFIED
  route is sampled, see "Sampling and score", not harvested). A series that gained a volume of the first year or later (or without a year; an old volume newly digitised is no
  news) since it was last read, whose journal is FOLLOWED and active and whose route is ACTIVE, gets a LIVE `HARVEST_HTML` for
  that route (dedup key `harvest:html:r<route>:LIVE:<from>:start`, none while one is live), because the HTML cron does not
  visit ZOBODAT routes. The saved volume list, the mapping, the route and that task are one transaction, so a failure between
  them loses no signal: the retry finds the volume new again.
- An admin corrects a mapping from the journal page: `PUT /api/admin/sources/{id}/zobodat-series` moves a series (with its route and
  its membership of the collection) to another journal or detaches it (`docs/journal-admin.md`). That is a pin (`zobodat_series.admin_set`): the job never maps such a series again, and
  does not read a detached one at all, until an admin releases it (`RESET`).
