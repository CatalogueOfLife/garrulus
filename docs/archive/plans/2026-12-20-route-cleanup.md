# Route Cleanup Plan (garrulus.app)

> Runs only with Markus's go-ahead, after the route delete (`docs/archive/plans/2026-12-20-route-delete.md`) is
> deployed (web only, no migration; Jenkins `TARGET` `web`).

**Goal:** remove the routes that cannot work, keep the rows that stop automatic paths from adding a dead route again,
and look into the routes that never ran.

**Snapshot:** `GET /api/admin/routes` on 2026-12-20, 2,351 routes: 1,840 ACTIVE, 298 BROKEN, 24 PAUSED, 108 PENDING,
74 VERIFIED (and 7 ACTIVE on journals that are not FOLLOWED). All 298 BROKEN routes belong to FOLLOWED, active journals.

## Rules

- **Delete** a dead route of origin ADMIN: nothing adds it again, and the row is no use.
- **Pause** a dead route of origin SEED, DISCOVERED or REGISTERED: deleting it would let seeding, discovery, the Europe
  PMC probe, OAI beacons, candidate hints or the ZOBODAT job add the same route again; a PAUSED row stops them
  (`insertIfAbsent` finds it).
- **Re-read before acting:** the script fetches every route again and acts only when its status and error still match
  the group (a route that recovered since the snapshot is left alone).
- **Dry run first:** the script prints group, route id, journal, URL and the action; Markus reads it, then the same
  script runs with `--apply`.

## Groups

| Group | Routes | Rule that selects it | Action |
|---|---|---|---|
| B1 Wiley `/feed/<issn>/most-recent`, HTTP 403 | 111 ADMIN FEED | BROKEN, URL host `onlinelibrary.wiley.com`, error contains `HTTP 403` | Verify 5 again first; if all still 403, delete all; if any passes, verify all again instead and re-run the plan a week later |
| B2 Wiley `action/showFeed`, robots.txt | 119 ADMIN FEED (118 added 2026-12-20) | BROKEN, Wiley host, error starts `robots.txt of` | Delete |
| B3 other robots.txt refusals | 12 ADMIN FEED (Chicago ×2, APA, banglajol ×4, acspublisher ×3, two more OJS) | BROKEN, error starts `robots.txt of`, not Wiley | Delete |
| B4 items do not belong | 11 ADMIN FEED (two are OJS announcement feeds) | BROKEN, error `items do not belong to this journal` | Delete; list the journals for a site lookup (Website tab) |
| B5 not a feed | 12 ADMIN FEED (OJS gateways answering HTML, Polish Polar Research) | BROKEN, error starts `Not an RSS feed` | Delete; list the journals for a site lookup |
| B6 OAI | 22 DISCOVERED OAI (biotaxa.org ×6, unknown hosts ×4, 404s, 403s, unreadable answers) | BROKEN, layer OAI | Pause |
| B7a feeds refused or gone, automatic | 5 DISCOVERED FEED (smujo.id ×4 HTTP 403, vestnik-rsn.ru) | BROKEN FEED, DISCOVERED, HTTP 403/404/410 | Pause |
| B7b feeds refused or gone, admin | 6 ADMIN FEED (journal.unram.ac.id ×3 404, FUDMA 404, jipas 410, agrocalidad 403) | BROKEN FEED, ADMIN, HTTP 403/404/410, not Wiley | Delete |
| D1 replaced | route 1523 (Wiley `1522239X`, BROKEN; 2232 ACTIVE for the same journal) | by id | Delete |

Totals: delete 161 (B2 119, B3 12, B4 11, B5 12, B7b 6, D1 1) and, depending on the check, B1's 111; pause 27.

## Inspect, no bulk action

- **ACTIVE, never harvested (35):** 24 OAI created 2026-11-27 to 2026-12-09, 1 Europe PMC, 1 Magtech, and 9 FEED added
  on 2026-12-20 (these run at the next feed cron, `0 15 */3 * * *`; re-check after 2026-12-22). For the OAI ones, read
  the indexer log for `HARVEST_OAI` of each route and the task table (`DEAD` tasks) and decide per route.
- **Two OAI routes read one journal twice:** Zootaxa (863 DISCOVERED `mapress.com/index/oai`, 326 SEED `mapress.com/zt/oai`)
  and European Journal of Taxonomy (772 DISCOVERED site-wide `index/oai`, 328 SEED journal endpoint). Compare their
  `set` configs; when the site-wide route reads the same records, pause it (DISCOVERED: pause, not delete).
- **PAUSED (24):** 20 DISCOVERED OAI and 1 ceased Europe PMC route stay paused (they are the rows that keep the routes
  out). The 3 ADMIN FEED routes paused without an error: delete each when its journal has another ACTIVE FEED route,
  else leave it.
- **ACTIVE on journals that are not followed (7):** nothing harvests them (only harvestable journals are scheduled);
  leave them, they are ready if the journal is promoted.
- **PENDING OAI on CANDIDATE journals (99):** discovered routes that wait for a promotion; leave them.

## Steps

- [x] 1. Deploy the route delete (web only); check `DELETE /api/admin/routes/<id>` on route 1523 (D1) by hand: 204, gone.
- [x] 2. B1 check: `POST /api/admin/routes/<id>/verify` for five B1 routes; read them back after the tasks ran.
- [x] 3. Write `scripts/route-cleanup.py` (Python 3, standard library only; `ADMIN_TOKEN` from the environment, base URL
      `https://garrulus.app`; pages `GET /api/admin/routes?limit=500`; groups as in the table, B1 only with `--b1`;
      dry run by default, `--apply` to act with `DELETE /api/admin/routes/<id>` or `PATCH /api/admin/routes/<id>`
      `{"status":"PAUSED"}`; one request every 0.2 s; a TSV log of every action and answer). Commit it.
- [x] 4. Dry run; it also counts the followed journals without an OpenAlex id that are not onboarded and would be
      left without a usable route (each gets a BACKGROUND `ONBOARD_SOURCE`, a 120-day Crossref pass). Markus reads the
      output and says go.
- [x] 5. `--apply` (with `--b1` when step 2 says so). Expected: 161 (or 272) deletes and 27 pauses, all 204/200.
- [x] 6. Read the counts again (`GET /api/admin/routes?status=BROKEN` total): expected 0 BROKEN FEED routes of origin
      ADMIN, 0 BROKEN DISCOVERED routes.
- [x] 7. Site lookups for the B4 and B5 journals (23), by hand on the admin Journals page; add the feeds that pass.
- [x] 8. Work through "Inspect, no bulk action"; note the outcome here and move this plan to `docs/archive/plans`.

## Outcome (2026-12-21)

- Step 1: `DELETE /api/admin/routes/1523` answered 204, a second call 404.
- Step 2: the five B1 routes checked (1969 Ibis, 1841 Medical and Veterinary Entomology, 1732 Journal of Zoology, 1655
  The Plant Journal, 1556 Ethology) all passed: Wiley no longer refuses the VM. B1 was not deleted; the other 105 were
  verified again, and all 116 Wiley `/feed/` routes are ACTIVE.
- Steps 4 and 5: 3,018 routes read; 161 deleted (B2 119, B3 12, B4 11, B5 13, B7b 6; B5 had one more OJS gateway
  answering HTML than the snapshot) and 27 paused (B6 22, B7a 5), all 204/200; 42 journals were left without a usable
  route, none of them sent back to onboarding (each has an OpenAlex id or was onboarded). Log:
  `route-cleanup-2026-12-21.tsv` in the RSS feeds data folder.
- Step 6: 2,857 routes, 0 BROKEN (1,956 ACTIVE, 775 PENDING, 75 VERIFIED, 51 PAUSED).
- Step 7: site lookups 6 to 29 for the 24 B4/B5 journals (homepage; Journal of Medicinal and Industrial Plants by its
  feed's site, Scientific Papers: Animal Science and Biotechnologies by its OJS address). 10 recommended a feed that
  passes for the journal, and **each was the feed deleted an hour before**: the B4/B5 errors had passed (HTML served now
  and then, a newer batch of items that matches). Added again as routes 3020 to 3029, all ACTIVE after `VERIFY_ROUTE`.
  3 lookups failed ("site unavailable": Acta Aquatica, Jurnal Agrium, Jurnal Ternak); 11 found no feed that passes, 7
  of them with an OAI endpoint offered (`otherRoutes`), not added.
- Step 8: 26 ACTIVE routes never harvested. 25 belong to journals not onboarded (4 candidates, by design; 21 followed,
  whose `ONBOARD_SOURCE` waits at BACKGROUND behind the backlog of about 294,000 `LINK_WORK` tasks). Arnaldoa (1239) is
  onboarded: its endpoint answers `ListRecords` for set `Arnaldoa` with HTTP 500, which `HarvestOutage` treats as an
  outage and retries every 30 minutes without limit (534 tasks over 11 days, the route never BROKEN); paused. Zootaxa and
  European Journal of Taxonomy: both pairs harvested the same records; the site-wide DISCOVERED routes 863 and 772
  paused. The paused ADMIN feeds 1710 (Meat and Muscle Biology) and 1458 (Revista Latinoamericana de Herpetología) were
  deleted (each journal has another ACTIVE feed); 1783 kept (its journal's only feed).
- Open: a limit on outage retries per route (Arnaldoa); onboarding behind the backlog; the 3 failed lookups again.

## Lessons for adding routes in bulk

- A route's error is a sample of one moment: re-check a sample of any group before deleting it, not only Wiley's
  (10 of the 24 B4/B5 feeds passed an hour after they were deleted).
- Check robots.txt before registering: 131 of the 2026-12-20 routes (Wiley, Chicago, APA) fail on it. The old-feed check
  of that day fetched the feeds without reading robots.txt; Garrulus's own `VERIFY_ROUTE` then refused them.
- Wiley serves feeds only at `/feed/<issn>/most-recent` (allowed by robots.txt). It answered the VM with HTTP 403 for
  most journals on 2026-12-20 and served them all on 2026-12-21: a refusal of a whole publisher may be passing, so check
  a sample again before deleting.
