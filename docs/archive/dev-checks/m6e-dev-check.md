# M6e dev check (per-site HTML adapters)

The dev check of M6e (ADR-0014, spec `docs/archive/specs/2026-12-10-m6e-html-adapters-design.md`). The adapters ship
with **no routes** and nothing seeds them, so nothing on garrulus.app touches these sites until a route is added.
**Every step on garrulus.app below needs Markus's go-ahead before it is done**; each first fetch of a site is a deliberate
act. Nothing was fetched while building: the fixtures are synthetic (the real sites' element structure, invented titles,
authors and abstracts) and the selectors are as tested on 2026-12-09 (`docs/research/2026-12-09-html-adapter-sites.md`).

## Local run

None beyond the build. A journal per adapter cannot be added against a local copy: there is no local copy of these
sites and the fixtures are synthetic, so locally only the tests run: `mvn -B verify` (the unit tests of the toolkit and of
each adapter, and `HtmlLayerIT`, which covers a visit end to end against WireMock: works, sightings, PDF candidates, state, a 304,
a failure twice in a row, a continuation, a growing newest issue, a 404 inside one issue (an issue page, a Taiwania RIS), a
link with a space, the issue before the newest read again and Taiwania's RIS asked only of new articles) and `cd frontend && npm test && npm run build` (the admin forms accept layer
`HTML`).

## garrulus.app checklist

Admin calls as in `docs/archive/dev-checks/m6d-dev-check.md` (`adm`, `task`). The helper below shows a journal's routes and state; `<sid>` is the
journal's id and `<rid>` the route's.

```
data/run/psql.sh -c "select id, layer, status, last_error, last_ok, onboarded_at, http_etag from source_route where source_id = <sid>"
data/run/psql.sh -c "select * from html_route where route_id = <rid>"
data/run/psql.sh -c "select issue_key, label, first_seen, last_read, (select count(*) from jsonb_object_keys(entries)) entries, cardinality(unparsed) unparsed from html_issue where route_id = <rid> order by first_seen desc limit 20"
```

1. **Deploy.** The indexer first (it migrates V22: `html_route`, `html_issue`, the two admin notice kinds), then web (it
   validates the schema and knows layer `HTML`). Check `flyway_schema_history`. With `GARRULUS_HARVEST_ENABLED` as it is:
   the HTML cron (`GARRULUS_LAYERS_HTML_CRON`, `0 0 7 * * *` UTC) only enqueues for ACTIVE HTML routes, and there are none.
   `HARVEST_HTML=2` is in the default `GARRULUS_INDEXER_TYPE_LIMITS`; a server that sets the variable itself must add it.
2. **Per adapter, in this order: Koleopterologische Rundschau (`kr-coleoptera`), Taiwania (`taiwania`), Acta Musei Moraviae
   (`amm-biol`); then, after the PDF route is switched on (`GARRULUS_GROBID_URL`, `docs/archive/dev-checks/m6d-dev-check.md` phase 3), Bishop Museum
   (`bishop-op`) and BJE (`bje`).** Their value is the abstracts of the first three; Bishop and BJE have only titles, authors and PDFs, and
   their text comes from the PDF route. For each, with Markus's go-ahead:
   1. Find the journal (Journals page, search by title or ISSN) or add it: with its ISSN (look it up on the
      journal's own site first) or, if it has none, with the ISSN-less form (title and homepage). If a journal exists twice, merge
      first (a merge needs Markus's go-ahead as well).
   2. Set the tier to FOLLOWED: without it nothing is harvested.
   3. Add the route on the journal's page, layer `HTML`, config `{"adapter":"kr-coleoptera"}` (resp. `taiwania`, `amm-biol`,
      `bishop-op`, `bje`; no `base`). Adding it queues `VERIFY_ROUTE`: **the first fetch of the site** (robots.txt, the listing
      and the newest issue). Or by call: `adm -X POST localhost:18080/api/admin/sources/<sid>/routes -d '{"layer":"HTML","config":{"adapter":"kr-coleoptera"}}'`.
   4. Watch `VERIFY_ROUTE`: a new route becomes VERIFIED, or ACTIVE at once when the journal has an OpenAlex id and is not
      onboarded yet (the general route rule, `VerifyRouteHandler.passed`; a route onboarded before is ACTIVE too). A journal
      that is already onboarded gets VERIFIED: unlike a feed, an HTML route has no "journal onboarded" rule. `last_error`
      is empty and `html_route` is reset. The verification reads the newest issue; when that one has fewer entries than the
      adapter's minimum (a new volume with its first papers), it also reads the issue listed after it and holds that one to
      every expectation. A BROKEN route names its reason: "unknown adapter" (a typo), "listing: no issues listed" (the site
      changed or the page was not the expected one), "issue ...: n entries (expected at least m)", "issue ...: HTTP 404
      from ...", "authors on x% of n entries (expected y%)", "robots.txt disallows ..." or "search=no". Do not work around a
      refusal; report it.
   5. A VERIFIED route: wait for the nightly rollout (or queue the onboarding by hand as in `docs/archive/dev-checks/m6d-dev-check.md` step 3,
      with `HARVEST_HTML`): the onboarding pass reads the newest issue and the issues dated within 120 days and the route
      goes ACTIVE. For a journal without an OpenAlex id the pass also onboards the journal and queues the route backfill
      (`ROUTE_BACKFILL`), which reads every older issue from `garrulus.first-year` on. A route that went ACTIVE at once has
      no onboarding pass: its first read is the HTML cron's LIVE visit (`0 0 7 * * *` UTC, behind the harvest switch),
      which reads the issues dated within the last 120 days, the two newest and, from then on, only new issues and the
      two newest again. **For a journal with an OpenAlex id** (either way) nothing queues the route backfill, as for every
      route layer: with Markus's go-ahead queue `task '{"type":"ROUTE_BACKFILL","payload":{"sourceId":<sid>},"priority":"BACKFILL","dedupKey":"route-backfill:manual:<sid>"}'` once the route is ACTIVE, so that
      the site's older works OpenAlex lacks are read. Look at `html_issue` and the counts:

      ```
      data/run/psql.sh -c "select state, text_level, count(*) from work where source_id = <sid> group by 1,2"
      data/run/psql.sh -c "select abstract_jats_source, count(*), count(*) filter (where abstract_jats is not null) with_abstract from work where source_id = <sid> group by 1"
      data/run/psql.sh -c "select scheme, count(*) from work_identifier i join work w on w.id = i.work_id where w.source_id = <sid> group by 1"
      data/run/psql.sh -c "select s.layer, count(*) from work_sighting s join work w on w.id = s.work_id where w.source_id = <sid> group by 1"
      data/run/psql.sh -c "select origin, outcome, count(*) from work_pdf_link l join work w on w.id = l.work_id where w.source_id = <sid> group by 1,2"
      ```

      Compare with the research: the counts per issue and the fill rates (KR: about 25 papers a volume, abstracts on
      about 19 of 26, PDF on all; Taiwania: 25 to 30 papers an issue, title, authors, DOI `10.6165/tai.<year>.<vol>.<page>` and
      abstract with italics on all; AMM: about 7 papers an issue, title, authors, PDF and abstract on all, bilingual titles
      verbatim; Bishop: about 5 to 15 PDFs a year, 390 of 858 segments parse and every recent one; BJE: 4 to 10 numbers a
      year, one h3 pair each). Works have a `HTML` sighting, a `URL` identifier (a DOI too for Taiwania), no licence (closed)
      and for KR, AMM and Taiwania a JATS abstract with source `HTML`. The work page shows "Journal website" under "Sources".
   6. The PDFs: `work_pdf_link` rows of origin `HTML`; once the PDF route runs, the Status page's "PDF store" and "PDF hosts,
      last 30 days" show the site's host, its outcomes (`OK`, `NOT_PDF`, `DOWN`, `ROBOTS`, ...) and the files in the CLOSED tree
      (never OPEN: no licence). A host that refuses (401/403/429 or an HTML page five times) is skipped for 30 days; report it.
3. **BJE: the menu comes from the home page.** The adapter reads the site menu from `/` (`a[href^="/cm/belgian-journal-entomology-"]`,
   one link per year plus a 1999-2008 page). Confirm in the first visit that the listing holds the year pages
   (`select issue_key, label from html_issue where route_id = <rid>` after the onboarding, and the log line "HTML route n (bje):
   m issues listed"). If the menu is not on `/` (the research saw it on the pages inside the site), the verification fails with
   "no issues listed" and the adapter's listing page is to be changed; do not guess a URL on the live site.
4. **Bishop: papers without a "published online" date are skipped.** Only segments that carry "[published online <date>]" of a
   year the layer keeps are entries; an older or undated format is neither an entry nor a failure, and nothing is logged for
   it. Check that every PDF the page lists that carries an online date is a work, e.g. count
   `a[href^="pdf/op"]` links of the page by hand against `select count(*) from work where source_id = <sid>`; a recent paper
   whose date is missing on the page stays out until the museum adds it. Report any such paper to Markus rather than
   loosening the regex.
5. **Quiet and broken notices, after a week.** The route is visited once per `revisit` (7 days for KR, Bishop and BJE, 14 for AMM, 1 day for
   Taiwania): check `html_route.last_visit` advances and `failed_visits` stays 0, and `last_error` of the route is empty. A
   `304` on Bishop's listing (the log line "the listing is unchanged") is right when nothing was published. Then:

   ```
   data/run/psql.sh -c "select kind, subject, created, mailed_at, outcome from admin_notice where kind like 'HTML_ADAPTER_%' order by id desc limit 20"
   ```

   `HTML_ADAPTER_BROKEN` means two failed visits in a row: read the route's `last_error`, look at the live page by hand, change
   the adapter, deploy, "Verify again" (that resets `html_route`). `HTML_ADAPTER_QUIET` means no new issue for 1.5 times the
   cadence (KR, AMM, Bishop 12 months, Taiwania 4, BJE 6): the journal may have paused or moved, or the adapter misses its new
   issues. A new article in a known issue (a growing page) counts as fresh, so neither notice should come in the first
   week. The coverage monitor's `layer_health` for `HTML` follows after a day; no zero-yield FAILING without a DONE run that day.
6. **Taiwania's daily re-read** reads the two newest issue pages every day and asks RIS only of articles the route does not
   hold yet (a handful a day at most; about 25 to 30 for each issue read the first time): check the host's row in the
   Status page's HTTP section for answer times and 429s, and lengthen the revisit in code if the site objects. A RIS that
   answers 404 fails its issue (`last_error` "issue 71/4: HTTP 404 from ..."), the other issue is stored; two such visits
   in a row make the route BROKEN with `HTML_ADAPTER_BROKEN`.

## Open

- Whether any of the five sites asks a crawler delay in its robots.txt beyond the 5 s default (KR, AMM and Bishop had no
  robots.txt in the research; BJE has the standard Drupal one).
- The next adapters (Die Orchidee, Avonia, Palaeontos) are decided per need, one at a time.
