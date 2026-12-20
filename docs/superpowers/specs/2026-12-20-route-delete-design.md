# Deleting a route (design, 2026-12-20)

## Why

An admin can pause a route or leave it BROKEN, but never remove it. Dead routes pile up: 298 of the 2,351 routes on
garrulus.app are BROKEN, 122 of them added on 2026-12-20 from old feed lists (Wiley and others refuse by robots.txt or
HTTP 403). They clutter the routes list and the journal pages and say nothing useful. A delete, plus a plan for which
routes to delete or pause, clears them.

## Goals, non-goals, anti-goals

- Goal: an admin deletes one route, a journal's or a publisher feed, from the API and the admin pages.
- Goal: a written cleanup plan for the routes on garrulus.app, run only with Markus's go-ahead.
- Non-goal: bulk delete in one call (the cleanup loops over single deletes), a tombstone that keeps a deleted automatic
  route from coming back, any change to the indexer's harvest code.
- Anti-goal: a delete that leaves a followed, not yet onboarded journal without a live route and without a pending
  onboarding (it would never be onboarded).

## Approaches

1. **Delete any route (picked).** Any origin; the admin page warns that a SEED, DISCOVERED or REGISTERED route may be
   added again by seeding, discovery, the Europe PMC probe, OAI beacons, candidate hints or the ZOBODAT job, and
   suggests Pause to keep it out for good (a kept row is what stops `insertIfAbsent` from adding the same route again).
   Simple, and the admin decides.
2. Delete only ADMIN routes, pause the others. Safer against re-creation but blocks removing a wrong automatic route.
3. Delete plus a tombstone table checked by the six creators. Durable, but a migration and six code paths for a problem
   Pause already solves.

## Design

- `DELETE /api/admin/sources/{id}/routes/{routeId}` (the route must belong to the journal) and
  `DELETE /api/admin/routes/{routeId}` (any route, also a publisher feed), admin token or session as the other route
  endpoints. 204 on success; 404 for an unknown journal, an unknown route, a route of another journal or a merged id.
- The row goes with its HTML layer state (`ON DELETE CASCADE`). Queued tasks of the route end on their own (a layer
  job logs "route n no longer exists", `VERIFY_ROUTE` "nothing to verify").
- When the deleted route was the last PENDING, VERIFIED or ACTIVE route of a followed, active, not ceased journal that
  is not onboarded, `ONBOARD_SOURCE` is enqueued, as `VERIFY_ROUTE` does when it marks such a route BROKEN.
- Admin pages: a "Delete" button in `RouteActions` (journal page and routes list) with a confirmation; for a SEED,
  DISCOVERED or REGISTERED route the confirmation names the re-creation risk and suggests Pause.
- Docs: `docs/journal-admin.md` (endpoint), `docs/harvest.md` route section if it lists the route endpoints. Admin
  endpoints are not in `openapi.yaml`.

## Left to the builder

The mapper statement, the transaction shape and the onboarding check's query; the button's look follows the existing
`RouteActions` buttons and `ConfirmButton` (or its equivalent).

## Cleanup plan

`docs/superpowers/plans/2026-12-20-route-cleanup.md`: the groups of routes on garrulus.app, what happens to each
(delete, pause, inspect, leave), counts and exact calls. Nothing runs without Markus's go-ahead.
