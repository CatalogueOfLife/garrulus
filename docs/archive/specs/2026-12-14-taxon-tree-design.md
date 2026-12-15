# Taxon tree to drill into (short design)

Asked by Markus 2026-12-14.

## Intent

A COL taxon tree with paper counts beside a list of papers, to see which taxa a set of papers covers and to narrow the
list by drilling down. Markus's words: open the tree at the lowest common root; the last opened taxon filters the papers
shown; only the single path to that taxon is shown, with its children if it has any, and no other siblings; clicking a
taxon higher on the path moves the focus back up. Count any names, not just titles. Style it as the tree on a work page.

## Decisions

- **What counts (Markus):** a paper counts for a taxon when it names it or a taxon below it anywhere outside the
  references (title, abstract or body; `NOT work_name.only_reference`), the rule of the existing `taxon` filter and of
  `taxon_stats.works`. Unplaced names are not in the tree.
- **Fast, precomputed only (Markus, 2026-12-14):** a tree counted live under arbitrary filters is too slow; the tree is
  read from tables the nightly `REBUILD_STATS` fills, and is offered only where those tables answer:
  - **All papers, or a year range** (Markus: the coverage of one year is wanted): `taxon_stats` (taxon, year) summed
    over the years.
  - **One journal** (Markus: a spider journal needs more than taxonomic groups): a new `source_taxon_stats (source_id,
    taxon_id, works)` (V31), all years.
  - Search page: the tree shows when the filters are at most `taxon` plus either a year range or `source` (plus the
    default `hasNames`); with any other filter it is hidden and a line says the tree shows only without other filters
    than years or a journal. Journal page: always the journal's tree over all its papers and years, whatever its other
    toggles; the line under it says so.
- **Focus = the existing `taxon` filter.** Opening a child sets `taxon=<child>`; clicking a taxon on the path sets
  `taxon=<it>`; clicking the root clears `taxon`. The address keeps it, so links share the view. No new filter.
- **Lowest common root:** from the top, go down while there is exactly one child and it holds every paper its parent
  holds (equal counts); that taxon is the root. Computed over the page's filters without `taxon`.
- **Look (Markus: as on works):** the classes and type of `NameTree` (`work.module.css` `.tree`, `.treeTaxon`, ranks
  through `SciName`). The path from the root to the focus is one line joined by ` › `, as the shared root of a work's
  tree; every taxon on it is a link that moves the focus. The focus is ink, the rest grey. Its children are rows one
  level deeper, each with its paper count on the right as in the other facets. My calls: children sorted by count, then
  name; the first 20 shown, then "Show all n"; a leaf focus shows only the path.
- **Names of taxa:** a new table `taxon_node (id text PK, parent_id text, name text, rank text)` (V31), rebuilt by the
  nightly `REBUILD_STATS` from the classifications of the current release's `name_match` rows and their usages. Until
  the first rebuild after the deploy the tree is empty (hidden).
- **Counts:** a new public `GET /api/stats/taxa?taxon=&source=&yearFrom=&yearTo=` (`source` with a year is a 400).
  Answer `{"path":[{id,name,rank,works}],"children":[{id,name,rank,works}],"childrenTotal":n}`, path root first,
  children the first 20 by works (`?all=true`: every child). Added to `openapi.yaml`. Several kingdoms are joined under a
  first path entry "All" (id null). Synonyms are no nodes: their papers count at the accepted taxon.
- **Feeds and follows:** the journal page's feed and follow do not know `taxon`, so they hide while it is set, as for the
  other journal-page filters. The search page's follow already takes a taxon.

## Not in this change

- Synonyms, unplaced names and the article's verbatim classification in the tree.
- A tree on taxon or name pages.

## Left to the builder

Query shapes and indexes; the nightly cost of `source_taxon_stats` (it unnests the same paths `taxon_stats` does).
