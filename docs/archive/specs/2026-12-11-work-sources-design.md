# Where a work came from ("Sources") — design (short)

Status: built 2026-12-11.

Approved by Markus 2026-12-11 ("both yes"), from the sketch in the conversation.

**Why.** Garrulus merges one article from several harvest layers; a reader (and an admin checking a record) should
see which services found it, when, and which of them gave the metadata, the abstract and the full text, with a link to
each record where one exists.

**Goals.** A "Sources" label on the public work page (both designs) that opens a short list; the same data in
`/api/works/{id}` as `provenance`. **Non-goals.** No new storage, no record of which feed or OAI repository a layer
read beyond the identifiers already kept; nothing about closed full text beyond its route name.

**Approach.** One sensible way: read what is stored. `work_sighting` (layer, first seen), `work.meta_layer` (whose
metadata), `abstract_jats_source`/`abstract_source` (whose abstract), `content.route` of the served or best content
(whose full text), and the work's identifiers for the links (CROSSREF and DATACITE → their own record of the DOI (api.crossref.org, api.datacite.org; decided 2026-12-11), not doi.org, OPENALEX → its work,
EUROPEPMC → PMID/PMCID, ZENODO, JSTAGE, MAGTECH, OAI, BLR → its Zenodo/Plazi id, FEED → the `URL` identifier).

**Design.**
- `provenance`: `{"layers":[{"layer","label","firstSeen","url"|null,"roles":["metadata"|"abstract"|"fulltext"]}],
  "abstract": <label or null when the abstract came from a top-up or the full text>, "fulltext": <route label or null>}`.
  Layers in the order first seen. A role a layer does not hold (an abstract from a top-up such as SciELO, full text from
  PMC) is named in the two top-level fields. `content.source_url` is never exposed.
- Labels: Crossref, OpenAlex, Europe PMC, DataCite, OAI-PMH repository, J-STAGE, Magtech site, BLR, Zenodo, Journal
  feed; content routes Pensoft, Europe PMC, PMC, OpenAlex (TEI), GROBID, OAI JATS, Institutional.
- Work page: a small "Sources" label near the identifiers that opens a popover (Mantine) with one line per layer:
  label, "first seen <date>", the record link, and the roles; the newspaper design uses the same component in its type.
- `openapi.yaml` documents the new field.

**Left to the builder.** Exact placement and styling within the brand tokens; date format as elsewhere on the page.
