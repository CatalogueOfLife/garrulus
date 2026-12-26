# ADR-0017: ZOBODAT, a consented host with its own pace

Date: 2026-12-18. Status: accepted, live on garrulus.app (Markus, 2026-12-24). ZOBODAT confirmed the agreement on
2026-12-21. The switch `garrulus.zobodat.enabled` is off by default, so only an installation that sets it asks the site.

## Context

Design: `docs/archive/specs/2026-12-18-zobodat-route-design.md` (with `2026-12-18-collections-design.md`, whose curated
collection `zobodat` groups the series), plan `docs/archive/plans/2026-12-18-collections-and-zobodat.md`. ZOBODAT
(www.zobodat.at, the Zoological-Botanical Database, GitHub issue #3) hosts about 1,338 publication series and about
500,000 works, many of them taxonomic series without DOIs that never reach Garrulus through Crossref or OpenAlex. It
has no feed, OAI or API, and sits behind Anubis. Before this, `zobodat.at` was an excluded host
(`garrulus.discovery.feeds.exclude-hosts`): nothing was fetched from it.

## The agreement

In a call on 2026-12-18 (Markus; ZOBODAT confirmed the written summary on 2026-12-21, and nothing runs against
zobodat.at before Markus agrees):

- Garrulus may use and store all ZOBODAT PDFs, as long as it does not pass them on. Snippets around names may be shown.
- One request per second, never more than one at a time.
- No feed, OAI or API exists, so the site is crawled; its structure is simple and its URLs and ids are stable.
- Anubis: an allow-list by IP range is possible, but not before 2027. ZOBODAT would welcome Garrulus solving the
  challenge itself and using the token. (On 2026-12-21 ZOBODAT allow-listed Garrulus's IP addresses for good, earlier
  than planned; solving the challenge stays as the fallback.)
- ZOBODAT wants to use Garrulus to search names in its literature.
- Not settled: showing abstracts. Volumes before 2000 (`garrulus.first-year`) are left out for
  now: their volume list is read, their articles and PDFs are not.

## Decisions

- **The switch.** `garrulus.zobodat.enabled` (`GARRULUS_ZOBODAT_ENABLED`, default false) lifts the exclusion of
  zobodat.at and nothing else: the series job, the `zobodat` adapter, sampling of its routes and PDF downloads run only
  when it is on, and tasks that need it wait (a deferral that uses no attempt) without a request. Below them, `PoliteHttp`
  itself refuses zobodat.at and its subdomains while the switch is off (`HostRefused`, nothing sent), so no other path
  (an admin's route, another adapter, a top-up) can reach the site either. `zobodat.at` stays in
  `exclude-hosts` also afterwards, so site lookup, feed discovery, templates and registrations never fetch it. The PDF
  route had not consulted the excluded hosts at all; it now refuses a link or a redirect hop onto one (zobodat.at only
  with the switch), whatever origin brought the link.
- **Pace: one at a time, one second.** `garrulus.http.max-in-flight` (`host=n,...`) gives a limiter key a fair
  semaphore held from before the request until its body is read or it failed; with the switch on, `zobodat.at` is 1 and
  its interval at least 1 s whatever the variable says (`HarvestConfig`), so the condition does not depend on a setting
  that may be forgotten. The key
  `zobodat.at` covers the site, every subdomain and every channel (pages, PDFs, robots.txt, the Anubis exchange), so no
  channel limiter bypasses it; `GARRULUS_CRAWL_HOST_DELAYS` gets `zobodat.at=1s`. The PDF route waits for the slot only
  a few seconds and otherwise defers the candidate (`BUSY`), so ten content workers do not pile up behind one host; HTML
  harvests and sampling wait. A per-host daily PDF cap (`garrulus.content.pdf.host-daily-caps`, VM `zobodat.at=40000`)
  keeps ZOBODAT from eating, or being starved by, the shared caps. The weekly series read is one task per series, so the
  one-a-second pace spreads over the run.
- **The challenge exception (amendment to ADR-0014).** The one case where a bot challenge is answered: a host in
  `garrulus.http.challenge-hosts` (empty; the VM sets `zobodat.at`), whose owner agreed. Garrulus computes the SHA-256
  proof of work itself, keeps the token cookie in memory only (a restart solves again), sends it to that host only, and
  keeps its own User-Agent. Every request of the exchange obeys the same spacing and slot, and one solve runs at a time.
  A challenge it cannot solve (or one met while solving is paused for the hour after a failure, or on a host that is not
  listed) is a refusal, `ChallengeRefused`, never content: an HTML issue fails and stores nothing, so no volume is
  recorded as read while the site refuses. An unsolved one gives an admin notice (`CHALLENGE_UNSOLVED`) and no retry
  loop. Built and tested against a pinned Anubis
  container, never against zobodat.at.
- **Storage.** A ZOBODAT PDF enters the PDF route as a candidate of the HTML layer. With no licence it is kept closed
  (`pdf-closed/`, never served or linked by `web`), and only names, acts and snippets are kept from its text, which is
  what the agreement allows; the abstract GROBID reads from a closed PDF is not shown (checked for ZOBODAT), so showing
  abstracts needs no extra switch until ZOBODAT agrees to it. The work page credits the source through the `ZOBODAT`
  identifier and its link; the collection page and the Attributions page credit ZOBODAT.
- **Series and routes.** `zobodat_series` (V36) holds the series index and what each series page said; the weekly
  `ZOBODAT_SERIES` job maps a series to a journal (ISSN, then the series id, then an exact title key, else a new journal of
  origin `ZOBODAT`, CANDIDATE, CEASED when its newest volume is before the first year), adds it to the collection
  `zobodat`, and gives it the HTML route `{"adapter":"zobodat","series":N}`. An existing journal is never re-tiered or
  ceased by the job: the admin list shows a `CEASE` proposal; a series whose ISSNs come to find another journal moves there
  with its route, unless they still find its own. The HTML cron skips these routes; the series job queues the
  live harvest when a followed journal's series gained one of the newest two volumes, the route's backfill when it gained
  an older one (digitised late, from the first year on, which a live visit would not read), and the end of a route's onboarding queues its own backfill
  from the first year (`RouteBackfill.enqueueRoute`), also for a journal OpenAlex holds. Sampling reads an HTML route
  and the text of up to five PDFs transiently (nothing stored) so candidates are chosen by measurement; a journal that
  cannot be measured yet gets no sample row and is not tried again for 14 days, and a PDF host that stays busy defers
  a sample three times at most. An admin can move a series to another journal, detach it or release
  it again (`PUT /api/admin/sources/{id}/zobodat-series`, `docs/journal-admin.md`); the decision is a pin.
- **The matching rule (amendment to ADR-0008).** ZOBODAT lists no DOI and joins a German and an English title in one
  string, so the title rule rarely finds an article Crossref or OpenAlex holds. A record without a DOI therefore joins the
  work of the same journal, year, volume number and first page, and of the same issue when both have one (`38_2` is
  issue 2; ambiguity joins none; a different strong identifier of the
  same scheme blocks it). `ZOBODAT` is a strong identifier scheme (`publikation_articles.php?id=N`).

## Consequences

- Going live was planned as a sequence with Markus's go-ahead each step (spec section 9): ZOBODAT confirmed the written summary (2026-12-21);
  indexer deployed first (V35, V36), then web; VM environment `GARRULUS_ZOBODAT_ENABLED=true`,
  `garrulus.http.challenge-hosts=zobodat.at`, `GARRULUS_CRAWL_HOST_DELAYS` with `zobodat.at=1s`, `garrulus.content.pdf.host-daily-caps=zobodat.at=40000`; one
  `ZOBODAT_SERIES` by hand and a look at the mapping; a pilot with one followed series shown to ZOBODAT; further series
  approved from the sampled candidates.
- About 500,000 works on one GROBID take months; the downloads are not lost meanwhile. The pace, not the code, is the
  limit.
- An admin's mapping is a pin (`zobodat_series.admin_set`): MOVE keeps the series (and its route and membership) on the
  chosen journal whatever its ISSN says, DETACH leaves it with no journal, pauses its route on the old one and stops the job
  from reading it; both stay until RESET gives the series back to the job's rules.
- Anubis's default policy challenges only User-Agents containing "Mozilla", which Garrulus's does not; ZOBODAT may never
  challenge it. The written summary asks ZOBODAT for its Anubis version and policy; an unknown answer fails safe into a
  refusal and a notice.
- When ZOBODAT stops answering, Garrulus sends nothing for 30 minutes and then one request (`garrulus.http.site-pause`,
  ADR-0015, amendment 2026-12-26). In the outage from 2026-12-25 on its Anubis protection still answered while every page and PDF
  behind it ended in a 502 or no answer after 60 s, so an Anubis page does not count as an answer.
- ZOBODAT's licence statements in some series headers (Linzer biologische Beiträge: CC BY 4.0 from 2022) are not parsed;
  an admin can record one through the licence values (V34).
