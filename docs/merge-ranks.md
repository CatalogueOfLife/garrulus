# How a work's metadata is merged

Several layers can describe the same article: Crossref, OpenAlex, Europe PMC, an OAI repository, a feed, and others.
They are joined into one work through shared identifiers (`WorkUpsert`, ADR-0008; the weak `URL` match only within one
journal, ADR-0013; a record without a DOI also by journal, year, volume, first page and, when both have one, issue, ADR-0008). This page says
which layer's value a work keeps, field by field. The code is `store/.../work/WorkMerger.java` (`merge`), the ranks are
`store/.../work/Layer.java`.

**Keep this page up to date.** Change it in the same commit as `Layer`, `WorkMerger`, `jatsRank`/`textRank`, the
language order or the top-up rules. `MergeRanksDocTest` (store) fails when the table below differs from `Layer`.

## Layer ranks

A lower rank wins. A layer's record may take over the bibliographic fields when its `biblio` rank is lower than or
equal to the rank of the layer that set them last (`work.meta_layer`), and the access fields likewise with the `access`
rank (`work.access_layer`). A layer only claims a group when its record carries at least one value of it.

| Layer | biblio | access | Note |
|---|---|---|---|
| CROSSREF | 0 | 1 | The DOI's registration agency: the publisher's own deposit. |
| OPENALEX | 1 | 0 | Wins the access fields (open-access status, location). |
| EUROPEPMC | 2 | 3 | |
| DATACITE | 2 | 3 | The DOI's own registration agency for DataCite DOIs (repositories and journals that register there). |
| OAI | 3 | 2 | The journal's own repository. |
| JSTAGE | 3 | 2 | The publisher's platform, J-STAGE (Japan), ranked as OAI and Magtech. |
| MAGTECH | 3 | 2 | The journal's own Magtech site (Chinese journals). |
| BLR | 4 | 4 | Plazi's Biodiversity Literature Repository on Zenodo. |
| ZENODO | 4 | 4 | Journals that publish on Zenodo (by community or journal title), ranked as BLR; a work in both joins by DOI. |
| FEED | 5 | 5 | Journal RSS/Atom feeds: fills gaps only, every other layer wins. |
| HTML | 5 | 5 | Per-journal site adapters (M6e): fills gaps like FEED. |

Equal ranks (EUROPEPMC and DATACITE; OAI, JSTAGE and MAGTECH; BLR and ZENODO; FEED and HTML) mean the later record wins the group.

## Fields

- **Bibliographic** (the `biblio` rank): publication date, year, volume, issue, pages, authors, type, and the title
  while the work has not been named yet. A layer's non-null value replaces the stored one when the layer wins; a null
  never erases a value; a value fills a null whatever the rank.
- **Title, once named:** from the state `NAMES_FOUND` on, the title is frozen (the stored mentions point into it).
  Titles in other languages and machine translations are `work_text` rows (ORIGINAL, PARALLEL, MACHINE), not merged.
- **Access** (the `access` rank): open-access status, licence, best open-access URL. The raw licence values behind the
  licence are kept per layer (`work_licence`, in the record's order; copyright statements left out): each layer's
  licence is `LicencePolicy.layerLicence` of its values, and when the reading of a value changes the work's licence is
  computed again from them: the best-ranked layer with a licence, the latest among equal ranks, which is where the
  merge arrives (`docs/content.md`, "Licence values and pages"). A Crossref record of a work that is already known
  brings its JATS abstract and its licence, which fills a missing one.
- **Fill only, never replaced:** OpenAlex id, DOI, journal (`source_id`), PMCID, OpenAlex check time.
- **Never merged from a layer:** the language. It is decided from evidence by `LanguageDecider`, where a declared
  language counts in this order: MAGTECH, JSTAGE, SCIELO, OAI, EUROPEPMC, then any other layer.

## Abstracts

A work can hold a JATS abstract and a plain-text abstract; each is ranked on its own. A better rank replaces the stored
one; an equal rank only when it comes from the same source as the stored one (so two layers with overlapping windows do
not swap it every night).

| JATS source (`abstract_jats_source`) | rank |
|---|---|
| CROSSREF | 0 |
| any other source, or none | 1 |
| FEED | 2 (replaced by any other) |

The JATS sources of the repository layers, `ZENODO`, `DATACITE` and `JSTAGE`, and `HTML` (the per-journal site adapters) fall under "any other source" (rank 1):
they replace a feed's abstract and are replaced only by Crossref's.

| Plain-text source (`abstract_source`) | rank |
|---|---|
| CROSSREF_JATS | 0 |
| any other source containing JATS | 1 |
| any other source, or none | 2 |
| OPENALEX_INVERTED | 3 |

A feed's JATS abstract (often a teaser) is never kept next to a plain-text abstract: it is dropped when the work has
one. The finder and the page read the JATS abstract first, else the plain text (`WorkUpsert.effectiveAbstract`).

## Not a layer: abstract top-ups

Europe PMC, Springer Nature, SciELO and CiNii fill in an abstract after the content routes (ADR-0010). They write only
when the work has no abstract or only a feed's (`WorkUpsert.hasNonFeedAbstract`), never through the merge.
