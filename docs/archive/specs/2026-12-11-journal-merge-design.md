# Merging duplicate journals — design (short)

Approved by Markus 2026-12-11 ("just move the works, write the plan").

**Why.** Garrulus can hold one journal twice, and neither the automatic fold (`SourceFold`, candidates without works
or admin curation only) nor an admin ISSN edit (409: the other journal holds it) can join them. Case: garrulus.app
sources 350 (The Journal of Antibiotics, ISSNs 0021-8820/1881-1469, OpenAlex S154771817) and 19749 (the same title,
no ids, BROAD), added by hand through the ISSN-less form because only a website was at hand; that form's duplicate
check (title key and homepage host) did not see 350.

**Goals.** An admin merges one journal into another; afterwards everything lives on the survivor, and links, feeds
and follows of the removed journal keep working. Duplicates are easier to find, and the ISSN-less form warns about them.

**Non-goals.** No merging of duplicate works (decided: works are only moved; two copies of one article stay until
an identifier joins them, `MERGE_WORKS`); no automatic merging beyond today's fold; no un-merge.

**Approaches.** (A, chosen) an indexer task `MERGE_SOURCE`, queued by web, reusing `SourceFold`'s moves under the
same identity locks; (B) web merges synchronously in the admin transaction — rejected: the fold machinery, its locks
and the follow-ups (route verification, identification) live in the indexer, and two code paths would drift.

**Design.**
- `POST /api/admin/sources/{id}/merge {"into":n}` → 202 `{"id"}` (task `MERGE_SOURCE {"from","into"}`, LIVE, key
  `merge-source:<from>`); 400 for `into` equal to `id`; 404 for an unknown journal; 409 `{"error"}` when the two
  have different OpenAlex ids (the monthly seeding would bring the removed one back) or a journal was already merged.
- The task, under `IssnLinkMapper.lockIdentity` for both journals' keys and then their row locks: moves the works
  (`work.source_id`), then what a fold moves (signals, lookup identifiers, journal languages, routes, raw
  classifications, samples, registrations, coverage, sightings, follows, `continued_by`, the admin ISSN lists and the
  homepage), then the identity (`updateIdentity`: ISSNs and ISSN-L, OpenAlex id, publisher, country, host where the
  survivor has none). The survivor keeps its title, tier, status, disciplines and curation. The removed journal's row
  is deleted and `source_redirect (from_id, to_id, merged_at)` written; redirects that pointed at the removed journal
  now point at the survivor. Afterwards, as after a fold: `VERIFY_ROUTE` for the survivor's PENDING routes when it is
  followed, and `IDENTIFY_SOURCE` when it gained an ISSN (completes it and folds any third copy).
- Tasks that still name the removed journal (a harvest job's `sourceIds`, `SAMPLE_SOURCE`, `IDENTIFY_SOURCE`,
  `LINK_SOURCE`, `DISCOVER_FEEDS`, `ONBOARD_SOURCE`, ...) end DONE with an INFO instead of failing (the merged routes run again
  under the survivor at their next cron).
- Redirects: `/api/sources/{id}`, `/api/sources/{id}/...` sub-resources, `/feeds/source/{id}.atom`, the link preview
  `/source/{id}` and `/api/works?source=` resolve a removed id to its survivor; the SPA's journal page shows the
  survivor (the API answers it, with its own id, and the page replaces the address).
- Admin: "Merge into…" on the journal page (id or search, a confirmation naming both journals with their works,
  routes and follows counts); `GET /api/admin/sources/duplicates` lists groups of journals with one `JournalTitleKey`
  (Journals page, "Possible duplicates"); the ISSN-less add form warns (does not refuse) when any journal has the
  same title key, whatever its host.

**Calls made after the approval (to check).** The 409 for two different OpenAlex ids; tasks naming a removed journal
end DONE; the add form warns rather than refuses.

**Left to the builder.** Batch size of the work move (one statement is fine at Garrulus's scale), the exact admin
layout, the duplicates query (Java over all titles is acceptable for an admin page).
