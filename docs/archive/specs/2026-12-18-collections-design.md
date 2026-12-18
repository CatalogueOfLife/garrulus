# Collections of journals (design)

Asked by Markus 2026-12-18, after the ZOBODAT call.

## Intent

A collection is a named group of journals and series, kept by an admin. The first is "ZOBODAT", the series ZOBODAT
hosts: ZOBODAT wants to use Garrulus to find names in its own literature, and a collection gives that one handle in the
API, the feeds and the website. Collections are meant above all for API users. Markus's words: a flexible collection
structure for API users would be very useful; collections should appear on the website, but not prominently in the main
menu; perhaps as a filter and a link on the journals page.

## Goals

- Named, admin-maintained collections of journals (`source` rows), with a short public description.
- Every public filter that takes one journal today (`source=<id>`) gets a sibling `collection=<slug>`: the works list,
  the journal list, the taxon tree; plus a collection feed and a COLLECTION follow.
- On the website: a collection filter and links on `/journals`, a page per collection, and the collections a journal
  belongs to on its page. No entry in the main menu.

## Non-goals

- Tags on works (thematic or otherwise), membership of single works, and membership by rules (a host, a DOI prefix, where
  a PDF lives). Discussed 2026-12-18 and set aside: thematic tags are a later project of their own; the model below must
  not block membership rules later.
- Collections made by API users or signed-in users.
- Rules other than website domains (DOI prefix, publisher text, PDF host, ISSN lists).
- Walking all works of a collection: `/api/works` keeps its offset limit of 10,000, and there is no cursor paging or
  export (Markus, 2026-12-18: a collection is searched for names, never read whole; build it when someone asks).
- A collection on the Newspaper front page.

## Anti-goals

- A collection filter that disagrees between Elasticsearch and SQL: the list, its facets and feeds (Elasticsearch) must
  match what a follow is matched by (SQL), as `WorkSearchAgreementIT` checks today.
- Turning journals that are not public into public ones through a collection: the collection page and
  `/api/sources?collection=` show only public journals (active and FOLLOWED), as `/api/sources` does today.

## Approaches (Markus chose 1, 2026-12-18)

1. **A collection table and a member table, the filter expanded at query time** (chosen): `collection=zobodat` becomes
   the set of member journal ids and filters the existing Elasticsearch field `source` (a `terms` query, as `level`,
   `subfield`, `oa` and `country` already expand through `JournalFacts`). No search schema change, no reindex; a change of
   members takes effect within the `JournalFacts` refresh (a minute). Fine up to thousands of journals per collection.
2. A `collections` field in every work's search document: slightly faster queries, but a search schema version, a
   two-step deploy, and a reindex of a journal's works whenever its memberships change. Worth it only once single works
   can be members.
3. Free tags on journals: cheapest, but no description, homepage or page, which Markus wants.

## Design

### Data (migration V35)

- `collection (id bigserial PK, slug text UNIQUE NOT NULL, title text NOT NULL, description text, homepage text,
  created_at, updated_at)`. `slug`: lower case `[a-z0-9]+(-[a-z0-9]+)*`, at most 40 characters. My call: the slug is fixed
  once created (feeds, follows and links carry it); the title can change.
- `collection_source (collection_id bigint REFERENCES collection ON DELETE CASCADE, source_id bigint REFERENCES source ON DELETE CASCADE,
  origin text CHECK (origin IN ('ADMIN','RULE','DOMAIN','ZOBODAT')), added_at, PRIMARY KEY (collection_id, source_id))`,
  index on `source_id`. A journal may be in several collections. `collection` also has `kind` and `domain`, and there
  are `collection_rule` and `collection_exclusion` (see "Automatic collections by website domain"). The foreign keys of
  `collection_source` and `collection_exclusion` to `source` are `ON DELETE CASCADE` too: a deleted journal (a merged-away
  one) leaves its memberships and exclusions with it.
- `subscription.type` CHECK gains `COLLECTION` (target = the slug).
- Journal merges (`SourceMapper.xml` `moveToHolder`, called from `SourceFold`): memberships of the merged-away journal move
  to the survivor, without duplicates.
- My call on the number: V35 is held in `docs/search.md` for dropping `work.fts`, which waits for Markus. Flyway refuses a
  lower version after a higher one is applied, so collections take V35 and the `work.fts` drop moves to the next free
  number; `docs/search.md` and `CLAUDE.md` say so in the same commit.

### Filter semantics

- `collection` takes one slug, like `source` takes one id. An unknown slug is a 404 on the collection's own endpoints and
  feed, and a 400 (`unknown collection X`) as a filter. With `source` too, both apply (AND).
- The filter expands to **all** member journals, public or not, as `source=` does not check either; only the listings of
  journals (collection page, `/api/sources?collection=`) hold back journals that are not public.
- Elasticsearch: `JournalFacts` also loads `slug → member source ids`; `FilterQueries` adds `sourceIn(members)` (an empty
  collection matches nothing). SQL (`SearchMapper.xml` `where`): `w.source_id IN (SELECT cs.source_id FROM
  collection_source cs JOIN collection c ON c.id = cs.collection_id WHERE c.slug = #{f.collection})`.
  `WorkSearchAgreementIT` gets collection cases. `WorkFilter` gets the field (Builder and `withMentionedIn`).

### Public API (`web`, `openapi.yaml`, `docs/public-api.md`)

- `GET /api/collections`: `[{slug, title, description, homepage, journals}]`, `journals` = number of public members;
  sorted by title. A collection with no public member is still listed.
- `GET /api/collections/{slug}`: the same fields plus `journalIds` (public members).
- `collection=` on `/api/works` (and its facets), `/api/sources`, `/api/stats/taxa`. The taxon tree sums
  `source_taxon_stats.works` over the members (`source_id = ANY(...)`, correct because a work has exactly one journal);
  like `source`, `collection` with a year range is a 400. The frontend `treeScope` (`FilterSidebar` `TREE_KEYS`) admits
  `collection`.
- Feed `/feeds/collection/{slug}.atom`, with the same `mentionedIn`, `hasActs` and `level` options as the journal feed.
  README "Protocols" and `ProtocolsPage` list it.
- Link preview `/collection/{slug}` in `PagePreviewController` (title, description, canonical), like `/source/{id}`.
  The Apache vhost in the deploy repo (`garrulus/`) proxies the new path; that is a deploy step, noted in the plan.

### Follows

- A COLLECTION follow matches a work whose journal is a member when the hit is matched (membership, not names, like a
  SOURCE follow: `SubscriptionMatcher`, `HitMatcher` candidates by a join on `collection_source`). Its other options
  (`newNamesOnly`, `level` …) work as for a SOURCE follow.
- `SubscriptionController` accepts the type and validates the slug; `FollowButton`, `FollowActions`, `FollowingPage`
  (label "Collection", link `/collection/<slug>`) know it.

### Website

- `/journals`: a "Collection" select beside Title and Level, shown only when at least one collection exists (address
  `?collection=`); under the filters one quiet line "Collections: ZOBODAT · …", each a link to its page.
- `/collection/:slug`: title, description, homepage link, "Show papers" (the search with `collection=`), the feed link,
  Follow, the taxon tree over the collection, and its public journals as rows like the journal list (sorted by title).
  Both designs, type and colour from the tokens only.
- Journal page: a line "Collections: …" near Disciplines, only when the journal is in one.
- Search page: with `collection=` in the address, a visible, removable chip "Collection: <title>" (the `source` filter
  has no chip today; adding one for it is out of scope). `collection` is not a front-page key, so the Newspaper front page
  gives way to the list, as for `source`.

### Admin

- `AdminCollectionsController` (modelled on `AdminLicencePagesController`): list, create, edit title/description/
  homepage, delete (members go with it; COLLECTION follows of a deleted collection are deleted too, my call), add and
  remove members by journal id. Token or admin session as every admin endpoint.
- Admin pages: a "Collections" entry in the admin navigation; a collections page (table, create/edit dialog); a
  collection's members with "Add journal" (the existing journal picker) and remove.
- Admin journal page: the journal's collections, with add and remove.
- Admin journal list: a `collection=` filter, and a bulk action "Add to collection…" / "Remove from collection…" beside
  the bulk tier actions (selection or all matching, as `BulkTier`/`BulkAll`). My call: a collection of hundreds of
  series is not filled one by one.
- Where the ZOBODAT members come from: the ZOBODAT route (its own spec) creates or maps a journal per series and adds it
  to the collection `zobodat`; this work only provides the collection and the admin tools. Until then the collection can
  be created empty. Series that are CANDIDATE or CEASED are members too, but only public journals are listed publicly.
- `docs/journal-admin.md` describes it.

### Automatic collections by website domain

Markus, 2026-12-18: all journals of one domain (Springer, Nature, …) should form a collection automatically; he does
not want to maintain these by hand.

- `collection.kind`: `CURATED` (the admin's, above) or `DOMAIN`; a DOMAIN collection also has `domain` (unique).
- The domain of a journal is the registrable domain (public suffix + 1, e.g. Guava `InternetDomainName.topPrivateDomain`)
  of its homepage host (`source.host`): `link.springer.com` → `springer.com`, `zookeys.pensoft.net` → `pensoft.net`.
  Journals without a homepage belong to no domain collection.
- A nightly task (indexer, after `REBUILD_STATS` or within it; also queued by an admin) rebuilds them: a domain with at
  least 3 public journals (active, FOLLOWED; my call, so thousands of one-journal domains make no collections) gets a
  collection if it has none; every DOMAIN collection's members are replaced by all journals of its domain (public or
  not). Members of DOMAIN collections are never edited by hand.
- My calls: slug = the domain with dots as hyphens (`springer-com`; a curated collection cannot take a slug a domain
  uses, and the other way round the domain collection gets a `-domain` suffix); title = the domain, description
  "Journals whose website is on <domain>"; an admin may edit title and description once (e.g. "Springer"), the nightly
  rebuild keeps them. A DOMAIN collection that falls under the threshold or to no journals stays (links, feeds and follows
  keep working; it shows 0 journals) and is listed only while it has public journals.
- Several domains of one publisher (springer.com, biomedcentral.com; elsevier.com, sciencedirect.com) are separate
  DOMAIN collections. Where an admin wants them joined, a curated collection with a rule does it (next point).
- **Rules on curated collections** (Markus, 2026-12-18: rules are good too): a curated collection may have a list of
  domains (`collection_rule (collection_id, domain)`); the same nightly task adds every journal of those domains as a
  member with `collection_source.origin = 'RULE'` and removes rule members that no longer match. Members an admin added
  (`origin = 'ADMIN'`) are kept; an admin may exclude a journal from the rule (`collection_exclusion`), so a rule never
  re-adds it. Saving a rule queues the task at once.
- Not every domain becomes a collection (Markus): only domains with at least 3 public journals, as above.
- Website: on `/journals` the Collection select shows two groups, "Collections" (curated) and "Websites" (domain); the
  quiet line under the filters names the curated ones only. API: `kind` and `domain` in `/api/collections` answers, and
  `/api/collections?kind=CURATED|DOMAIN`.
- Admin: DOMAIN collections are listed with their kind; their members cannot be added or removed; "Rebuild domain
  collections" queues the task.

### Also in this work: admin journal list hides ceased journals by default

Markus, 2026-12-18: journals with only old works are kept as CEASED, and the admin search should not be flooded by them.
My call, using the Status select the admin journal list already has (Any / ACTIVE / CEASED / dormant) instead of a new
switch: with no `status` in the address the select shows ACTIVE and sends `publicationStatus=ACTIVE`; choosing "Any"
puts `status=any` in the address. The default does not apply (behaves as Any) when a title or ISSN search `q` is given,
when "Revival proposals only" is on (those are ceased journals), or with a `collection=` filter. The API default stays
"all"; only the admin page's default changes. Bulk "apply to all matching" uses exactly the filter shown.

## Left to the builder

Component and file names, dialog layout, query and mapper shapes, how `JournalFacts` stores the map, test split, and
whether the collection page reuses the journal list's row component.
