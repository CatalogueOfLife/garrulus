# Zenodo, DataCite and J-STAGE APIs: findings for the M6d phase 5 layers

Checked live on 2026-12-09 with the User-Agent `Garrulus/dev (+https://www.catalogueoflife.org)`, about 60 requests. The sample file names (`z*` Zenodo, `d*` DataCite, `j*` J-STAGE) name responses kept outside the repository; trimmed copies become test fixtures.

---------------------------------------------------------------------------------------------------

## 1. Zenodo records API

### Two JSON shapes (important)
- Default `GET https://zenodo.org/api/records?...` returns the **legacy Zenodo shape** (`hits.hits[].metadata.doi`, `metadata.journal{title,volume,issue,pages}`, `metadata.license.id`, `files[]` array).
- With header `Accept: application/vnd.inveniordm.v1+json` it returns the **InvenioRDM shape**
  (`pids.doi.identifier`, `custom_fields["journal:journal"]`, `metadata.rights[]`, `metadata.related_identifiers[]`, `files.entries{}`).
  Use this one: it has the ISSN and structured relations. Samples: `z2.json` (zoonova), `z4.json`, `z5.json` (Faunitaxys articles); legacy: `z1.json`, `z3.json`.

### Query parameters (all verified)
| Need | Works | Notes |
|---|---|---|
| newest first | `sort=newest` (also `oldest`; sort by `created`) | `sort=oldest` verified |
| page size | `size=N` | **anonymous max 25** (`size=26`, `100`, `101` give 400: `Page size cannot be greater than 25. Please use authenticated requests to increase the limit to 100.`) |
| paging | `page=N` (1-based) | `links.next` is a ready URL (`...&page=2&size=2&sort=newest...`). **Max 10,000 results**: `size=25&page=401` gives 400 `Invalid querystring parameters.` (page*size > 10000) |
| community | `communities=<id>` on `/api/records` **or** `/api/communities/<id>/records` | `communities=` with an unknown id is **ignored, returns 200 with all of Zenodo (total 7,992,294)**. `/api/communities/<unknown>/records` returns **404** `{"status":404,"message":"The persistent identifier does not exist."}`. Use the community endpoint to validate. |
| record window | `q=created:[2025-01-01 TO *]` and `q=updated:[2026-10-01 TO *]` both work (URL-encode `[`, `]`, spaces) | zoonova: `created>=2025` 16 of 53, `updated>=2026-10-01` 1. `created`/`updated` are the Zenodo record's timestamps (the `publication_date` can be much older; Plazi bulk-created old articles in Dec 2026) |
| combine | `q=A AND B` works | |
| journal title | `q=custom_fields.journal\:journal.title:"Faunitaxys"` (backslash-escaped colon, URL-encoded `custom_fields.journal%5C%3Ajournal.title%3A%22Faunitaxys%22`) | phrase match on analysed text: also matches the title of Plazi **taxonomic treatments** whose journal title is a long string containing "Faunitaxys" (1220 hits unfiltered; the first hit was a treatment). Always add the type filter |
| article filter | `type=publication&subtype=article` (query parameters) | works: Faunitaxys 1220 -> 190. `q=resource_type.id:publication-article` and `q=resource_type.type:publication AND resource_type.subtype:article` returned **0 hits** (do not use) |

Rate limit headers on every response: `x-ratelimit-limit: 30`, `x-ratelimit-remaining: N` (went 29 -> 17 over ~14 calls in ~60 s), `x-ratelimit-reset: <epoch s>`, `retry-after: 59`. So 30 requests/minute window for anonymous clients; calls 2 s apart stay under it.
Other: `content-type: application/json`, CORS open.

### Record fields (RDM shape, sample `z5.json`, Faunitaxys 10(60))
- Record id: `id` (string in RDM shape, number in legacy), also `recid` in legacy; `links.self_html` = `https://zenodo.org/records/18864008`; `links.self` = API URL; `parent.id` = concept record.
- **DOI**: `pids.doi.identifier` (RDM) / `doi` and `metadata.doi` (legacy). It is the **publisher's own DOI when one was registered**: `pids.doi = {"identifier":"10.57800/faunitaxys-10(60)","provider":"external"}` while a Zenodo-minted DOI has `"provider":"datacite"` (e.g. `10.5281/zenodo.23604359`). `doi_url`/`links.doi` mirror it. `pids.oai.identifier` = `oai:zenodo.org:<id>`.
- `metadata.related_identifiers[]` (RDM): `{identifier, scheme (doi|url), relation_type:{id}, resource_type:{id}}`; relation ids are lower case: `ispartof`, `haspart`, `issourceof`. In legacy shape they are camel case (`isPartOf`, `hasPart`, `isSourceOf`, `isIdenticalTo`). Observed: for a treatment, `{identifier:"10.57800/faunitaxys-13(13)", scheme:doi, relation_type:ispartof, resource_type:publication-article}` = the external article DOI (the article DOI of the parent article). For an article record, `haspart` -> `10.5281/zenodo.*` treatment records, `issourceof` -> gbif.org dataset URL. Records of ZooNova have **no** related_identifiers.
- `metadata.publication_date`: `"2022-12-31"` (full date; can be `YYYY` or `YYYY-MM`).
- `metadata.title`; `metadata.description`: **HTML** (`<p>`, `<div class="page">`, `<em>`, entities like `&ndash;`). Plazi articles: description is a citation line ("Roland Gerstmeier (2022): New species ... Faunitaxys 10 (60): 1-8, DOI: ...") not an abstract; ZooNova's is a real abstract in HTML.
- `metadata.rights[]` (RDM): `{id:"cc-by-4.0"|"cc0-1.0"|"cc-by-nc-nd-4.0", props.url, title.en}` (SPDX-like ids). Legacy `metadata.license.id`: `cc-by-4.0`, `cc-zero`, `cc-by-nc-nd-4.0`. `metadata.access_right` legacy: `open`. Check `access.record`/`access.files` in RDM for closed files.
- `custom_fields["journal:journal"]` (RDM): `{"title":"ZooNova","issue":"55","pages":"1-5","issn":"1759-0116"}`; Plazi/Faunitaxys: `{"title":"Faunitaxys","issue":"60","volume":"10","pages":"1-8"}` (no `issn` there). Legacy shape: `metadata.journal{title,issue,volume,pages}` (no issn).
  Other custom fields present on treatments: `dwc:*`, `openbiodiv:TaxonomicConceptLabel`.
- `metadata.creators[]` (RDM): `person_or_org{type, name, given_name, family_name, identifiers[{scheme:orcid,identifier}]}`, `affiliations[{name, id, identifiers}]`. Legacy: `{name, affiliation, orcid}`.
- `metadata.resource_type.id` (RDM): `publication-article`, `publication-taxonomictreatment`; legacy `{type:"publication", subtype:"article"|"taxonomictreatment"}`.
- `metadata.communities` legacy: `[{"id":"zoonova"}]`; Plazi records are in `biosyslit`. `metadata.subjects[].subject` = keywords.
- Files (RDM): `files.entries{"<key>": {id, key, size, checksum:"md5:..", mimetype:"application/pdf", ext:"pdf", access.hidden}}`; legacy: `files[{id,key,size,checksum,links.self}]`. PDF URL pattern: `https://zenodo.org/api/records/<id>/files/<urlencoded key>/content` (also `https://zenodo.org/records/<id>/files/<key>`). Faunitaxys article PDFs are named `source.pdf`.
- Keys that are never an article abstract: `metadata.description` of Plazi articles (citation line).

### Counts
Community totals (`/api/communities/<id>/records?size=1`, all resource types; communities exist = 200): zoonova 53 (50 with `communities=` + article filter), cactologia 47, ibermalaco 658, cathaica 17, faunitaxys 143.
Journal-title query, articles only (`type=publication&subtype=article`), journal title = `custom_fields.journal:journal.title`:
Faunitaxys 190, Catharsius La Revue 36, Besoiro 1, Halteres 194, Journal of the Ocean Science Foundation 226,
Annals of the Upper Silesian Museum in Bytom 64 (journal title stored as `ANNALS OF THE UPPER SILESIAN MUSEUM IN BYTOM, ENTOMOLOGY`), Basteria 24, Journal of Biodiversity and Conservation 7, Geomare Zoologica 8 (stored `GEOMARE ZOOLOGICA`), Zoolentia 34.
(The title phrase match is case-insensitive.)

---------------------------------------------------------------------------------------------------

## 2. DataCite REST API (`https://api.datacite.org/dois`)

Use `curl -g` (square brackets). JSON:API shape `{data:[{id,type:"dois",attributes,relationships}],meta:{total,totalPages,page?},links:{self,next}}`. Samples `d1`..`d9`.

| Need | Result |
|---|---|
| `prefix=10.57800` | works (477 DOIs, client `afcff.prod`, HAL; Faunitaxys DOIs like `10.57800/faunitaxys-10(18)`) |
| client of a DOI | `data[].relationships.client.data.id` (e.g. `afcff.prod`, `shf.croaa`, `cse.oxtiat`, `cdl.cdl`) |
| `client-id=cdl.cdl` | works (combine with `query=`) |
| `query=PalmArbor` with `client-id=cdl.cdl` | 130 hits (matches publisher string "PalmArbor, University of California ..."); prefix 10.21414 alone has 139 |
| `resource-type-id=journal-article` | works, lower-case kebab: `prefix=10.21414&resource-type-id=journal-article` -> 134 of 139. (Values: `journal-article`, `text`, ...) |
| `page[size]` | max **1000** (1000 returned for `page[size]=1000`) |
| cursor | `page[cursor]=1` starts; `links.next` = `https://api.datacite.org/dois?page%5Bcursor%5D=MTY1MTc3NTU2OTAwMCwx...&page%5Bsize%5D=2&prefix=10.57800`. NB: the `next` link **drops `sort=`** (and `query=`?) when a cursor is used: it keeps `prefix`, `page[size]`; check that the cursor carries the original sort. Without a cursor (`page[number]=2`) the `next` form is `page%5Bnumber%5D=2` (offset paging, limited to 10,000 results) |
| updated window | `query=updated:[2026-01-01T00:00:00Z TO *]` works (10.48716: 85 of 155); `sort=-updated` works (newest updated first) |
| prefix with no records | HTTP 200, `{"data":[],"meta":{"total":0,"totalPages":0,...},"links":{"self":...}}` (no `next`) |
| prefix counts | 10.57800 = 477; 10.48716 = 155 (client `shf.croaa`, Societe herpetologique de France, `bullshf.*`); 10.83318 = 2499 (client `cse.oxtiat`, Czech Entomological Society, klapalekiana.cz URLs); 10.21414 = 139 (client `cdl.cdl`, PalmArbor, ucanr.edu URLs) |

Record fields (all three registrants checked):
- `attributes.doi`, `url` (landing page), `publicationYear`, `titles[]{title,lang,titleType}` (titles contain HTML entities such as `&amp;`; `lang` may be absent/null), `creators[]{name,givenName,familyName,nameIdentifiers[],affiliation[]}`.
- `dates[]`: filled for Faunitaxys (`[{"date":"2022","dateType":"Issued"}]`), **empty** for 10.48716/10.83318/10.21414: use `publicationYear` (and `created`/`registered`/`updated` timestamps in attributes) as fallback.
- `descriptions[]{descriptionType:"Abstract", description, lang}`: present for Faunitaxys (one per language, en + fr), absent for the other three prefixes.
- `rightsList[]{rights, rightsUri, rightsIdentifier, rightsIdentifierScheme}`: present for Faunitaxys (`cc-by-nc-nd-4.0`), empty for the others.
- `container`: **empty `{}` for all four prefixes**. Journal name/volume/pages are not in `container`: Faunitaxys carries them in `publisher` ("Faunitaxys, 10(18): 1-4") and `sizes` (`["1-4"]`); the others have the publisher organisation in `publisher`. So a `query=` on container title does not work for these; narrow by `prefix=` (10.21414 is PalmArbor only) or by `client-id` plus query on publisher/url text.
- `types`: Faunitaxys `{resourceTypeGeneral:"Text", resourceType:"Journal articles", schemaOrg:"ScholarlyArticle"}`; others `resourceTypeGeneral:"JournalArticle"`. Filter by `resource-type-id=journal-article` misses the Faunitaxys ones (Text); do not filter for 10.57800.
- `contentUrl`: null everywhere. `formats:["application/pdf"]`, `language` (`en`, `fr`, null).
- Example Faunitaxys record: `d1.json`; example JournalArticle: `d2.json`, `d3.json`, `d4.json`.

---------------------------------------------------------------------------------------------------

## 3. J-STAGE WebAPI (`https://api.jstage.jst.go.jp/searchapi/do?service=3`)

Response: HTTP 200 `application/xml`, an Atom feed with prism/opensearch namespaces. **Errors are HTTP 200 too** with `<result><status>ERR_001</status>` and an empty `<entry/>`.
- Unknown `cdjournal` (or ISSN): `<status>ERR_001</status>`, `<opensearch:totalResults/>` empty (seen for `jjse`, `bnmnsa`, `jprotozool`, and `issn=0288-0172`).
- `sortflg=2` gives `ERR_014` (invalid parameter value; do not send `sortflg`).
- OK: `<status>0</status>`; `WARN_002` seen with `issn=` search yet results returned (treat as OK).
- Parameters that work: `cdjournal=<code>`, `issn=<issn>` (also eISSN: 1341-1160 found jjsystent), `material=<journal title keywords>` (fuzzy keyword search of the journal title, may match several journals), `pubyearfrom=2024`, `count=N`, `start=N` (1-based; `start=4&count=3` gave the next page). Max count not tested (the documented max is 1000); default order is oldest first (volume 1 first without pubyear filters), `sortflg` not usable.
- Totals: `<opensearch:totalResults>`, `<opensearch:startIndex>`, `<opensearch:itemsPerPage>`.

### Entry shape (`j3_cdjournal_jjsystent_..._start_1.xml`)
```
<entry>
 <article_title><en><![CDATA[...]]></en><ja/></article_title>          (also <title> flat, same text)
 <article_link><en>https://www.jstage.jst.go.jp/article/jjsystent/30/1/30_1/_article</en><ja>...-char/ja/</ja></article_link>
 <author><en><name><![CDATA[Yutaka NOTSU]]></name></en><ja/></author>
 <cdjournal>jjsystent</cdjournal>
 <material_title><en>Japanese Journal of systematic Entomology</en><ja>日本昆虫分類学会会報</ja></material_title>
 <prism:issn>1341-1160</prism:issn> <prism:eIssn>2759-9884</prism:eIssn>
 <prism:volume>30</prism:volume> <prism:number>1</prism:number>
 <prism:startingPage>1</prism:startingPage> <prism:endingPage>3</prism:endingPage>
 <pubyear>2024</pubyear>
 <prism:doi>10.69343/jjsystent.30.1_1</prism:doi>
 <systemcode>1</systemcode> <systemname>J-STAGE</systemname>
 <link href=".../article/jjsystent/30/1/30_1/_article/-char/ja/"/> <id>same</id> <updated>2025-07-31T09:00+09:00</updated>
</entry>
```
- **No abstract in the feed** (no `abstract` element). Titles/authors are `<en>` or `<ja>` (one empty); Japanese-only articles have the title in `<ja>`/`<title>` (CDATA).
- Article id: the URL path `article/<cdjournal>/<vol>/<no>/<article code>/_article` where the article code (`30_1`, `47_115`, `60_KJ00004345153`) is the last path part before `/_article`. Page-end `-char/ja/` variants are the Japanese version.
- `<updated>` = record update time (JST); `pubyear` is year only (the date is in the page meta).
- Volume number `prism:number` may be `1-2` etc.

### Journal codes (cdjournal), each confirmed by a search
| Journal | cdjournal | totalResults |
|---|---|---|
| Japanese Journal of Systematic Entomology (ISSN 1341-1160) | **jjsystent** (`jjse` = ERR_001) | 1197 |
| Venus | **venus** | 383 |
| Acta Phytotaxonomica et Geobotanica | **apg** | 606 |
| Edaphologia | **edaphologia** | 838 |
| Bulletin of the National Museum of Nature and Science Series A (Zoology) (ISSN 1881-9052) | **bnmnszool** (`bnmnsa` = ERR_001; Series B Botany is `bnmnsbot`) | 92 (via `material=` search, not the code) |
| Journal of Protistology | **jop** (`jprotozool` = ERR_001) | 11 (via `material=` search; ISSN blank in the feed) |
Unconfirmed assumption: the `bnmnszool` and `jop` totals come from `material=` searches; one `cdjournal=` call with these codes was not made.

### robots.txt and article page
- `https://www.jstage.jst.go.jp/robots.txt`: `User-agent: *` / `Disallow: /*_pdf` only. So `/article/.../_article` pages are **allowed** for a generic agent; **PDF links (`.../_pdf`) are disallowed**. No Crawl-delay for `*`. Named groups: Googlebot, TurnitinBot, NBDCbot, ciniibot, ASCPro16, Summon allow all; `bingbot` has `Crawl-delay: 5`.
- Article page (`https://www.jstage.jst.go.jp/article/jjsystent/30/1/30_1/_article`, head saved in `jstage-article-head.html`): HTTP 200, 63 KB. Meta tags:
  `citation_journal_title`, `citation_title`, `citation_publication_date` (`2024/07/15`), `citation_volume`, `citation_issue`, `citation_firstpage`, `citation_lastpage`, `citation_doi`, `citation_pdf_url` (= `.../30_1/_pdf`, robots-disallowed), `citation_issn` (twice, print + online), `citation_language` (`en`), `dc.identifier`.
  **No `citation_abstract`.** `<meta name="description">` is a generic site string ("Access full-text academic articles: J-STAGE is an online platform ...") and must be ignored. The abstract is in `<meta name="abstract" content="...">` and `<meta name="og:description" content="...">` (both the abstract text) and in the body `<div id="article-overiew-abstract-wrap">` ... `<div class="section-title-18">Abstract</div><div class="global-para-14">text</div>`. Page language: `<meta name="language" content="en">`; Japanese-language articles carry the Japanese text there.
- Article page carries an "OPEN ACCESS" tag (`freeaccess-tag-style`); the licence text is not in meta tags (not checked further).

### WebAPI terms
Not verified: `https://www.jstage.jst.go.jp/static/pages/WebAPI/-char/en` is a 404 and I did not find the right URL within the request budget. Check "J-STAGE WebAPI" terms (J-STAGE site, Terms and Policy) by hand before production use: from memory, use is free for non-commercial and commercial purposes with a source credit ("Provided by J-STAGE") required, but this is unconfirmed here.

---------------------------------------------------------------------------------------------------

## Seed configs

Layer names and config keys are proposals (new layers `ZENODO`, `DATACITE`, `JSTAGE`; adapt to the real route schema). Hit counts are what the live calls returned.

Zenodo, community route (verify with `/api/communities/<id>/records`, 404 = missing); use `type=publication&subtype=article`; hits = community total incl. non-article types:
```
ZENODO  {"community":"zoonova","type":"publication","subtype":"article"}            53 (50 articles)
ZENODO  {"community":"cactologia"}                                                   47
ZENODO  {"community":"ibermalaco"}                                                   658
ZENODO  {"community":"cathaica"}                                                     17
ZENODO  {"community":"faunitaxys"}                                                   143
```
Zenodo, journal-title route (`q=custom_fields.journal\:journal.title:"<title>"`, with `type=publication&subtype=article`):
```
ZENODO  {"journalTitle":"Faunitaxys","type":"publication","subtype":"article"}                                  190
ZENODO  {"journalTitle":"Catharsius La Revue","type":"publication","subtype":"article"}                         36
ZENODO  {"journalTitle":"Besoiro","type":"publication","subtype":"article"}                                     1
ZENODO  {"journalTitle":"Halteres","type":"publication","subtype":"article"}                                    194
ZENODO  {"journalTitle":"Journal of the Ocean Science Foundation","type":"publication","subtype":"article"}      226
ZENODO  {"journalTitle":"Annals of the Upper Silesian Museum in Bytom","type":"publication","subtype":"article"} 64
ZENODO  {"journalTitle":"Basteria","type":"publication","subtype":"article"}                                    24
ZENODO  {"journalTitle":"Journal of Biodiversity and Conservation","type":"publication","subtype":"article"}    7
ZENODO  {"journalTitle":"Geomare Zoologica","type":"publication","subtype":"article"}                           8
ZENODO  {"journalTitle":"Zoolentia","type":"publication","subtype":"article"}                                   34
```
DataCite (`prefix=` route; add `client-id` only when a prefix is shared; no container title usable):
```
DATACITE  {"prefix":"10.57800"}                                      477   (Faunitaxys, client afcff.prod, resourceTypeGeneral Text: no resource-type filter)
DATACITE  {"prefix":"10.48716"}                                      155   (client shf.croaa, Societe herpetologique de France)
DATACITE  {"prefix":"10.83318"}                                      2499  (client cse.oxtiat, Czech Entomological Society, several journals: filter by landing-page host klapalekiana.cz if only Klapalekiana is wanted)
DATACITE  {"prefix":"10.21414","resourceTypeId":"journal-article"}   134 of 139 (PalmArbor, client cdl.cdl; query=PalmArbor on the client alone gives 130)
```
J-STAGE (`https://api.jstage.jst.go.jp/searchapi/do?service=3&cdjournal=<code>&count=<n>&start=<n>`; counts over all years):
```
JSTAGE  {"cdjournal":"jjsystent"}     1197   (Japanese Journal of Systematic Entomology)
JSTAGE  {"cdjournal":"venus"}         383
JSTAGE  {"cdjournal":"apg"}           606
JSTAGE  {"cdjournal":"edaphologia"}   838
JSTAGE  {"cdjournal":"bnmnszool"}     92     (Bull. Natl. Mus. Nat. Sci. Ser. A (Zoology))
JSTAGE  {"cdjournal":"jop"}           11     (Journal of Protistology)
```
