# Prior art for Garrulus feeds and per-site HTML adapters

As of 2026-12-09. The question is how Garrulus should read generic RSS/Atom feeds, and then small journal sites that
have no API, feed or DOIs, through per-site adapters that tell an admin when a site has changed. The findings marked
"checked" were read in the source repositories or fetched live on that date; the rest come from the cited pages.

## Summary

- **Zotero** is the largest body of per-site scrapers: 753 web, import and search translators in JavaScript, each with
  embedded test cases. The code is AGPL-3.0. Its generic fallback, Embedded Metadata, is exactly the list of tags a
  small journal site may carry: `citation_*`, Dublin Core, PRISM, eprints, bepress and Open Graph. On hand-made issue
  tables of contents (TOCs) without such tags, translation-server returns little or nothing. That is Garrulus's target
  case, so running it as a service buys little. Its test format and its "multiple" item type are worth copying.
- **FiveFilters ftr-site-config** (CC0, about 2,060 files) is the closest model for a declarative spec: one plain-text
  file per host, XPath rules, and `test_url`/`test_contains` lines that a daily job checks. It extracts article bodies,
  not lists, so its data is of little use to Garrulus, but its test idea is.
- **RSS-Bridge** (Unlicense, 554 bridges) shows the cost of code-per-site with no live tests. The CI checks only the
  structure of each bridge plus a before/after HTML render for pull requests. Breakage reaches the maintainers through
  user bug reports (90 open "Bug-Report" issues).
- **Huginn's WebsiteAgent** gives two small but valuable rules: all extractors must yield the same number of matches,
  and an agent counts as not working when it has produced nothing within `expected_update_period_in_days`.
- **Breakage detection** in the research literature: verification by the statistics of extracted values
  (Kushmerick 1999/2000; Lerman, Minton & Knoblock 2003) catches most changes. Garrulus should combine pinned
  canaries, structural invariants, field-shape validation and yield against history.
- **Legal and ethical crawling.** Honour robots.txt (RFC 9309), and identify the crawler with a User-Agent. Garrulus
  is closest to the aipref "search" use. For any text Garrulus mines (abstracts, PDFs), check the TDMRep opt-out
  (`tdm-reservation`) and the EU DSM Art. 4 reservation, unless Art. 3 (research) is relied on. Garrulus's
  `PoliteHttp` has **no robots.txt check today** (checked: only `web` serves a robots.txt). That must come before
  any HTML crawling.

---

## 1. Zotero translators and translation-server

### How translators are written

- Repository: <https://github.com/zotero/translators>, with 753 `.js` files in the root (checked through the GitHub
  tree API). Each file starts with a JSON metadata header:

  ```json
  { "translatorID": "951c027d-74ac-47d4-a107-9c3069ab7b48", "label": "Embedded Metadata",
    "target": "", "priority": 320, "translatorType": 4, "browserSupport": "gcsibv",
    "lastUpdated": "2026-11-24 15:37:44" }
  ```

  - `target` is a regular expression on the URL; empty means "any page".
  - `translatorType` is a bitmask: 1 import, 2 export, 4 web, 8 search.
  - A lower `priority` wins. Site translators are usually 100; Embedded Metadata is 320, so it is the generic fallback.
- Two functions follow the header (<https://www.zotero.org/support/dev/translators/coding>):
  - `detectWeb(doc, url)` returns an item type (`"journalArticle"`), `"multiple"`, or `false`.
  - `doWeb(doc, url)` scrapes the page with the helpers `text(doc, sel)`, `attr(doc, sel, attr)` and
    `requestDocument`/`requestJSON`, builds `new Zotero.Item('journalArticle')` and calls `item.complete()`.
  - For a list page (search results or a TOC), `doWeb` builds an `{url: title}` map and calls
    `Zotero.selectItems(map)`. It then scrapes each chosen URL.
- Translators chain. Many site translators load Embedded Metadata with `translate.setTranslator("951c027d-…")` and
  only patch the fields it gets wrong. That is the "generic first, site-specific delta" pattern, and it suits Garrulus.

### The generic "Embedded Metadata" translator

`Embedded Metadata.js` (checked, 2,011 lines):

- It maps Highwire `citation_*` tags: title, journal_title, volume, issue, firstpage/lastpage, doi, issn/eIssn,
  pdf_url, abstract, author(s), publication_date/date/online_date, keywords, language.
- It reads namespaced tags through a prefix table: `dc`/`dcterms`, `prism` (1.2 basic), `eprints`, `og` and `so`
  (schema.org). bepress tags are caught by matching on the tag's ending (`strict=false`). For RDFa-like data it calls
  the RDF translator.
- It does **not** parse JSON-LD `<script type="application/ld+json">`. COinS and unAPI are separate translators
  (`COinS.js`, `unAPI.js`). `DOI.js` finds bare DOIs on any page (also as "multiple"). There are platform
  translators for `Atypon Journals`, `HighWire 2.0`, `Silverchair`, `SciELO`, `J-Stage`, `CiNii Research`,
  `Wanfang Data` and `eLibrary.ru`, among others. There is no OJS-specific web translator: OJS pages are covered
  by their `citation_*` tags.

### Test cases and how breakage is found

- Each translator ends with `/** BEGIN TEST CASES **/ var testCases = [...]`
  (<https://www.zotero.org/support/dev/translators/testing>):

  ```js
  { "type": "web", "url": "https://www.ajol.info/index.php/thrb/article/view/63347",
    "items": [ { "itemType": "journalArticle", "title": "Knowledge, treatment …",
                 "creators": [ {"firstName": "Akinwumi A.", "lastName": "Akinyede", "creatorType": "author"} ], … } ] }
  ```

  - `"items": "multiple"` asserts only that a list page yields several items, without fixing which ones.
  - `"defer": true` waits 10 s for pages built by JavaScript.
  - Tests are recorded with the Scaffold IDE, not written by hand. The expected value is a **full snapshot of the
    item**, so any change, even a harmless one, fails the test.
- CI (`.github/workflows/ci.yml`, checked) runs on push and pull request:
  - ESLint with a custom `eslint-plugin-zotero-translator`, and a `deleted.txt` consistency check.
  - On pull requests only, `.ci/pull-request-check/check-pull-request.sh` builds the Zotero Connector and runs the
    **changed** translators' live tests in Playwright Chromium (`browser-test.mjs`).
  - CI does not re-test all translators.
- Scheduled detection: the documentation says all translator tests run daily at 9 pm EST, with results at
  <https://zotero-translator-tests.s3.amazonaws.com/index.html>. When checked on 2026-12-09, that page loaded, but
  the per-day `index.json` files for recent dates (and a 2025 sample) were missing (AccessDenied). The public
  dashboard appears unpopulated. Forum threads report long outages before
  (<https://forums.zotero.org/discussion/comment/425197/>). A 2019 developer comment warns that failures there "aren't
  necessarily meaningful" because the environment differs from the Connector. In practice, breakage is found by users
  reporting failed saves on the Zotero forums.
- Lesson: a full-snapshot comparison against live pages is noisy, because live pages drift (a corrected author
  name, a new keyword). Garrulus should assert **invariants and a few pinned values**, not the whole record.

### translation-server

- Repository: <https://github.com/zotero/translation-server>. It is Node.js and pulls the translators repository in
  as a git submodule. Run it with `docker run -d -p 1969:1969 --rm --name translation-server zotero/translation-server`.
- Endpoints:
  - `POST /web` takes a URL as `text/plain`.
  - `POST /search` takes a DOI, ISBN, PMID or arXiv id.
  - `POST /import` and `POST /export?format=` convert formats.
  - Output is Zotero API JSON.
- **Multiple items**, from `src/webSession.js` (checked): when a translator calls `selectItems`, the server answers
  `300 Multiple Choices` with `{"url", "session", "items": {"<key>": "<title>", …}}`. The client posts the same object
  back with `items` trimmed to its choice, gets `200` and an array of items. A wrong session or a changed list gives
  `409`.
  - So a TOC is usable in two calls, but the first answer carries only keys and titles; the article URLs stay
    inside the translator.
  - Translations time out after 30 s (`SERVER_TRANSLATION_TIMEOUT`).
  - When no translator yields anything, the server falls back to a DOI found in the URL.
- **User-Agent:** by default it sends a Chrome User-Agent. The README asks deployers to set `USER_AGENT` so that
  sites can identify them. It does not read robots.txt itself (as far as the README says). Politeness would be
  Garrulus's job, in front of it.
- **Licence:** `package.json` says `"license": "AGPL-3.0-only"`; the translators are AGPL-3.0-or-later (licence
  block in every file; `.ci/AGPL` template).
  - **Separate process:** running the unmodified server as its own service and talking HTTP/JSON to it does not
    make Garrulus a derivative work. Wikimedia's Citoid does exactly this
    (<https://www.mediawiki.org/wiki/Citoid>). If Garrulus modified the server or its translators and exposed them
    over a network, AGPL §13 would oblige it to offer that modified source. Garrulus is public on GitHub anyway, so
    the practical burden is small.
  - **Porting:** translating translator code into Java makes a derivative work, which would have to be AGPL. The
    field mappings and the idea of a generic fallback are not copyrightable, so re-implementing them is fine. The
    test cases are part of the AGPL files; take URLs from them as ideas, not as copied fixtures.
- **Fit for Garrulus's target sites:** poor. The small society, museum and hand-made sites rarely carry
  `citation_*` tags, and their issue pages are tables or lists of PDF links. No Zotero translator will exist for
  them, and Embedded Metadata on such a page returns at most one `webpage` item. Translation-server would add a
  Node service and a 30 s timeout to give metadata that Garrulus can read directly from meta tags in a few hundred
  lines of jsoup.

## 2. Related tools and standards

### uBioRSS

- Leary, Remsen, Norton, Patterson & Sarkar, "uBioRSS: tracking taxonomic literature using RSS", *Bioinformatics*
  23(11):1434–1436 (2007), <https://doi.org/10.1093/bioinformatics/btm109>.
- How it worked: it scanned hundreds of journal RSS feeds daily (about 300 at launch,
  <https://lists.ku.edu/pipermail/taxacom/2006-January/094665.html>), ran taxonomic name recognition, and grouped
  items by classification (Species 2000, ITIS, NCBI). Users subscribed per taxon to feeds or weekly mail. That is
  Garrulus's alert model.
- Why it stopped: it lived at `names.ubio.org/rss/` on MBL infrastructure.
  - In 2015 uBio was down for weeks "mostly because there is no system administrator to look for them at Marine
    Biological Laboratory anymore" (<https://globalnames.org/news/2015/11/30/ubio-is-back/>;
    <https://lists.tdwg.org/pipermail/tdwg-content/2015-October/003553.html>).
  - A revival put uBio in Docker, but by 2020 users reported it as unsafe or unreachable
    (<https://lists.ku.edu/pipermail/taxacom/2020-June/134373.html>).
  - No funding statement was found. The visible cause is lost staff and maintenance, not a technical dead end.
- Lessons for Garrulus:
  - Feeds alone were enough to be useful in 2007.
  - The service died of operations, not design. Garrulus's monitoring (admin notices, layer health) is the right
    investment.
  - Feeds rot silently. uBioRSS had no per-feed health checks that we know of.

### Highwire `citation_*` and Google Scholar inclusion

- <https://scholar.google.com/intl/en/scholar/inclusion.html> asks for:
  - `citation_title`, `citation_author` (one tag per author), `citation_publication_date` (`2010/5/12`),
    `citation_journal_title`, volume, issue, firstpage, and `citation_pdf_url`;
  - "Dublin Core … as a last resort" (it accepts `bepress_citation_` and `prism.` too);
  - "each article and each abstract in a separate HTML or PDF file", each with its own URL;
  - **"a browse interface is necessary"**, with every article reachable from the homepage in at most ten simple links.
- Consequence: any journal that wants to be in Google Scholar already has a crawlable browse path (issue pages) and
  usually per-article meta tags. OJS, Janeway, Scholastica, WordPress plugins such as "Highwire tags" and most
  publisher platforms emit them. **The most common "adapter" is therefore: walk the browse path, then read
  `citation_*` on each article page.** Only sites without article pages need selectors for the fields.

### schema.org, COinS, unAPI

- **schema.org**:
  - [`ScholarlyArticle`](https://schema.org/ScholarlyArticle) is linked through `isPartOf` to a
    [`PublicationIssue`](https://schema.org/PublicationIssue) (`issueNumber`), then a
    [`PublicationVolume`](https://schema.org/PublicationVolume) (`volumeNumber`), then a
    [`Periodical`](https://schema.org/Periodical) (`issn`).
  - The DOI goes in `identifier` or `sameAs`; `pageStart`/`pageEnd`, `author` and `encoding`/`associatedMedia` hold
    the PDF.
  - It is found as JSON-LD on some platforms (e.g. some Janeway and WordPress SEO plugins), rarely on hand-made sites.
- **COinS** (<https://web.archive.org/web/2023/https://ocoins.info/>; ANSI/NISO Z39.88 KEV) is still found on old
  TOC pages:

  ```html
  <span class="Z3988" title="ctx_ver=Z39.88-2004&amp;rft_val_fmt=info:ofi/fmt:kev:mtx:journal&amp;rft.atitle=…&amp;rft.jtitle=…&amp;rft.volume=12&amp;rft.spage=1&amp;rft.date=2019&amp;rft_id=info:doi/10.…">
  ```

  It is **one span per citation, so a TOC page yields many items**. Zotero's `COinS.js` handles that.
- **unAPI** (<https://web.archive.org/web/2020/http://unapi.info/specs/>): `<link rel="unapi-server" href="…">` plus
  `<abbr class="unapi-id" title="…">` per item, then `?id=…&format=…`. It survives mainly in EPrints, some library
  catalogues and Open Library. Cheap to support, rarely seen.

### Sitemaps, WordPress REST, feed autodiscovery

- **Sitemaps** (<https://www.sitemaps.org/protocol.html>): `<url><loc>…</loc><lastmod>2026-11-30</lastmod></url>`,
  sitemap indexes, at most 50,000 URLs per file. Google uses `lastmod` only when it is "consistently and verifiably
  accurate" (<https://developers.google.com/search/docs/crawling-indexing/sitemaps/build-sitemap>). WordPress has a
  core sitemap at `/wp-sitemap.xml` since 5.5. A sitemap is a cheap change detector: a new article URL or a new
  `lastmod` on an issue page means work to do. Robots.txt may name it with `Sitemap:`. Java:
  crawler-commons `SiteMapParser` (Apache-2.0, release 1.6 on 2025-12-04).
- **WordPress REST API** (<https://developer.wordpress.org/rest-api/reference/posts/>):
  - Discovery is the `<link rel="https://api.w.org/" href="…/wp-json/">` tag and an HTTP `Link` header.
  - `GET /wp-json/wp/v2/posts?per_page=100&after=<ISO>&modified_after=<ISO>&_fields=id,link,title,date,modified,content`.
  - Custom post types appear under `/wp/v2/types`. Many society journals built on WordPress publish each issue as a
    post or page with attached PDFs (`/wp/v2/media?parent=<id>`).
  - This beats HTML scraping where it is enabled (some sites disable it for anonymous users).
- **Drupal**: core JSON:API (`/jsonapi/node/<type>`) is optional, rarely on. Drupal emits `/rss.xml` by default.
  **TYPO3** has no standard API; the `news` extension provides RSS. **Google Sites** has no feed and no API: HTML only.
- **Feed autodiscovery**:
  - `<link rel="alternate" type="application/rss+xml|application/atom+xml" href>` in `<head>` (RSS Board
    autodiscovery, <https://www.rssboard.org/rss-autodiscovery>; Atom RFC 4287 uses the same `rel`).
  - Also try the well-known paths: OJS `/<journal>/gateway/plugin/WebFeedGatewayPlugin/{rss,rss2,atom}`, WordPress
    `/feed/` and `/?feed=rss2`, Drupal `/rss.xml`.

### Journal feed variants

- **RSS 1.0 (RDF)** with the `dc:` and `prism:` modules is the richest. OJS's `rss.tpl` (pkp/webFeed, checked)
  declares `xmlns:prism="http://prismstandard.org/namespaces/1.2/basic/"` and emits:
  - per item: `dc:creator` (one per author), `dc:date`, `prism:publicationDate`, `prism:startingPage`,
    `prism:endingPage`, `prism:doi`, `dc:rights`, `cc:license rdf:resource` (when CC), `dc:subject`;
  - per channel: `prism:publicationName`, `prism:issn`, `prism:copyright`.
- **RSS 2.0** from OJS (`rss2.tpl`) has `title`, `link`, `guid isPermaLink`, `pubDate`, `description` (abstract),
  `dc:creator` (one joined string) and `dc:rights`. It has **no DOI**. Prefer OJS's RSS 1.0 feed when both exist.
- **Atom** (RFC 4287): `entry/id`, `link rel=alternate`, `published`, `updated`, `author/name`, `summary`/`content`.
- **PRISM** (<https://www.idealliance.org/prism-metadata>, namespaces 1.2 basic and 2.x/3.0): `prism:doi`,
  `prism:volume`, `prism:number`, `prism:startingPage`, `prism:coverDate`, `prism:issn`/`prism:eIssn`,
  `prism:url`, `prism:section`. Nature, Wiley, T&F and Springer feeds use it.
- Quirks already seen in Garrulus's research (`docs/research/2026-11-19-journal-harvesting-without-openalex.md`):
  - Frontiers writes a lowercase `<pubdate>`.
  - Springer feeds need a cookie jar to pass a redirect.
  - ScienceDirect feeds carry no DOI and no abstract, plus a TDM/AI reservation.
  - Feeds hold only the last 10 to 100 items.
  - Magtech feeds are already read by the MAGTECH layer.
- **JATS4R** (<https://jats4r.niso.org/>): recommendations for consistent JATS (permissions/licence, data citations,
  preprints, authors). It matters for the full text Garrulus already reads from OAI JATS, not for feeds or HTML.

### Scrapy, Spidermon, Apify, changedetection.io

- **Scrapy contracts** (<https://docs.scrapy.org/en/latest/topics/contracts.html>): docstring annotations on a parse
  callback, run with `scrapy check`.

  ```python
  def parse(self, response):
      """ @url http://www.example.com/issue/12
          @returns items 1 40
          @returns requests 0 0
          @scrapes title authors pdf_url
      """
  ```

  A contract is a live test URL with a **yield range** and **required fields**: the cheap, robust middle ground
  between "200 OK" and a full snapshot. Scrapy 2.20.0 was released on 2026-11-06 (BSD-3).
- **Spidermon** (<https://github.com/scrapinghub/spidermon>, 1.24.0, 2025-04): monitors after each spider run.
  - It validates items against a JSON Schema (or schematics models).
  - It checks item counts against a minimum, the share of items failing validation, error and retry counts, and
    finish reason, and can compare with previous runs through a stats collector.
  - Actions send Slack, mail or Sentry alerts.
  - This is the "monitor suite per run" design Garrulus should copy.
- **Apify / Crawlee** (<https://crawlee.dev>, v4.0.0 on 2026-12-03, Apache-2.0): Actors with an input schema and a
  dataset schema. The Apify platform alerts on failed runs and on dataset item counts. It is a commercial platform;
  only the pattern (dataset schema plus run monitors) is useful.
- **changedetection.io** (<https://github.com/dgtlmoon/changedetection.io>, 0.71.1 on 2026-11-30, Apache-2.0):
  - It watches a URL, optionally narrowed by CSS, XPath or JSONPath filters, or a visual selector through Playwright.
  - It diffs the text and notifies through Apprise, with "trigger/ignore text" and "restock" processors.
  - It detects *any* change, which is the wrong signal for Garrulus: a new issue is a wanted change, a template
    change is not.
  - What carries over is the **filter-then-hash** idea: hash only the structural skeleton, not the content.
- **Wrapper induction and maintenance research**:
  - Kushmerick, "Regression testing for wrapper maintenance", AAAI-99 pp. 74–79, and "Wrapper verification",
    *World Wide Web* 3 (2000). RAPTURE compares statistics of the extracted strings (length, word count, character
    classes) with those learnt from known-good runs.
  - Lerman, Minton & Knoblock, "Wrapper Maintenance: A Machine Learning Approach", *JAIR* 18:149–181 (2003),
    <https://doi.org/10.1613/jair.1145>. It learns token-type patterns per field from positive examples. Over a year
    with 27 wrappers it detected 35 of 37 changes (precision 0.73, recall 0.95), and it re-induced wrappers for ten
    sources (P 0.90, R 0.80).
  - Visual approaches (screenshot diffing, DOM-tree edit distance) are used commercially, but they are overkill for
    small static sites.

### Java libraries

- **jsoup** (<https://github.com/jhy/jsoup>, MIT): 1.24.1 on 2026-11-03, active. It does CSS selectors and,
  since 1.14.3, `selectXpath`. Use it for all HTML.
- **ROME** (<https://github.com/rometools/rome>, Apache-2.0): the latest release is 2.1.0 (2023-03-12), the last
  push was 2024-08, and Maven Central has nothing newer (checked). It is **dormant**. It still parses RSS 0.9x/1.0/2.0
  and Atom with modules (DC, and `rome-modules` for MediaRSS and others). PRISM support is weak, and it is lenient in
  ways that hide errors.
- **rssreader** (<https://github.com/w3stling/rssreader>, v3.12.0 on 2025-12): small and streaming, but it maps to its
  own item model and drops unknown namespaces.
- **Recommendation**: parse feeds with StAX (or jsoup in XML mode) into Garrulus's own model.
  - There are only three formats, and the namespaces needed are few (`dc`, `dcterms`, `prism` 1.2/2/3, `content`,
    `cc`, `atom`).
  - Tolerance (lowercase `pubdate`, broken entities) is then under Garrulus's control and visible in tests.
  - ROME is acceptable as a stop-gap, but it is a dependency with no upstream.
- **crawler-commons** (<https://github.com/crawler-commons/crawler-commons>, Apache-2.0, 1.6 on 2025-12): robots.txt
  rules (`SimpleRobotRulesParser`, RFC 9309 compliant since 1.4) and sitemaps.
- **google/robotstxt-java** (<https://github.com/google/robotstxt-java>) is Google's reference matcher ported to Java.
- **Apache Any23** (structured data extraction) is **archived** (2023). Parse JSON-LD with Jackson plus a few
  schema.org rules; microdata and RDFa are rare enough to skip. For trafilatura, goose3 and extruct see §3.

## 3. Declarative scraper configs

| Tool | Format | Per-site unit | Lists (TOC) | Tests in the config | Licence | Status |
|---|---|---|---|---|---|---|
| ftr-site-config | `key: XPath` lines | `host.txt` | no (single article) | `test_url`, `test_contains` | CC0 | active, pushed 2026-12-08 |
| RSS-Bridge | PHP class (`XPathAbstract` constants) or generic `CssSelectorBridge` parameters | `XxxBridge.php` | yes | `exampleValue` per parameter (for PR renders) | Unlicense | active, 554 bridges |
| Huginn WebsiteAgent | JSON `extract` with `css`/`xpath` + `value` | agent | yes | none; `expected_update_period_in_days` | MIT | active |
| Zotero | JavaScript | translator | yes (`multiple`) | `testCases` snapshot | AGPL | active |
| Scrapy | Python + contracts | spider | yes | `@url`, `@returns`, `@scrapes` | BSD | active |
| Morss | URL options and XPath rules | none | yes | none | AGPL | dormant (last push 2024-04) |
| Feed43 / PolitePol | hosted "make a feed" with a `{%}` pattern or a point-and-click selector | feed | yes | none | proprietary | hosted |

- **FiveFilters ftr-site-config** (<https://github.com/fivefilters/ftr-site-config>; directives at
  <https://help.fivefilters.org/full-text-rss/site-patterns.html>):

  ```
  body: //div[@id='artText']
  author: //ul[@id='author-list']/li/a[@class='author-name']
  date: //ul[@class='date-doi']/li[@id='artPubDate']
  test_url: https://journals.plos.org/plosone/article?id=10.1371/journal.pone.0175799
  ```

  - Further directives: `title`, `strip`, `strip_id_or_class`, `prune`, `tidy`, `single_page_link`,
    `next_page_link`, `find_string`/`replace_string` (patch broken HTML before parsing), `http_header(name)`,
    `autodetect_on_failure`.
  - `test_contains:` lines (e.g. in `mdpi.com.txt`) name text the extraction must contain.
  - The daily job at <http://siteconfig.fivefilters.org/test/> (checked) checks four things:
    1. at least one test URL;
    2. the test URL's host matches the file name;
    3. HTTP 200;
    4. the `test_contains` text is in the extracted content.
  - "We plan to expand these tests to include testing XPath expressions." On 2026-12-09 it listed **25 content
    failures and 328 HTTP failures**, each with a "Fix on GitHub" link. Health is crowd-sourced through that page.
  - The format came from Instapaper and is CC0, so it is reusable without conditions.
- **RSS-Bridge** (<https://github.com/RSS-Bridge/rss-bridge>):
  - A bridge is a PHP class with `NAME`, `URI`, `DESCRIPTION`, `MAINTAINER`, `PARAMETERS`, `CACHE_TIMEOUT` and
    `collectData()`, which fills `$this->items[]`.
  - `XPathAbstract` lets a bridge be declarative: `FEED_SOURCE_URL`, `XPATH_EXPRESSION_ITEM`, `…_ITEM_TITLE`,
    `…_ITEM_URI`, `…_ITEM_AUTHOR`, `…_ITEM_TIMESTAMP`, `…_ITEM_ENCLOSURES` (checked in `lib/XPathAbstract.php`).
  - `CssSelectorBridge` does the same with user parameters: `home_page`, `url_selector`, `url_pattern` (a regex
    filter on item URLs), and optionally `content_selector`, which follows each item.
  - Tests (`tests/BridgeImplementationTest.php`) check only class shape, constants and parameter definitions, never
    the live site.
  - The "PR Testing" workflow renders the changed bridges with their `exampleValue`s on the PR branch and on master
    and posts both HTML outputs on the PR for a human to compare.
  - Breakage is otherwise user-reported: 90 open issues labelled "Bug-Report" on 2026-12-09.
- **Huginn WebsiteAgent**
  (<https://github.com/huginn/huginn/blob/master/app/models/agents/website_agent.rb>):

  ```json
  "extract": {
    "url":   { "css": "#comic img", "value": "@src" },
    "title": { "xpath": "//*[@class='blog-item']/a", "value": "normalize-space(.)" },
    "page_title": { "css": "title", "value": "string(.)", "repeat": true }
  }
  ```

  - "whatever you extract MUST have the same number of matches for each extractor except when it has `repeat` set
    to true".
  - `working?` is `event_created_within?(expected_update_period_in_days) && !recent_error_logs?`.
  - Both are cheap structural health checks.
- **Article extractors** (trafilatura 2.4.0, 2026-11; goose3; Mozilla Readability; news-please, archived in 2026)
  find the main text and metadata of a *single article page* heuristically. trafilatura uses `htmldate` for dates.
  - Useful as an `autodetect_on_failure` fallback for an article landing page without meta tags.
  - Useless for TOCs.
  - All are Python, except Readability (JS).
- **Fess** (<https://github.com/codelibs/fess>, Java, Apache-2.0) is an enterprise search crawler. Its "web crawl
  config" (include/exclude URL regexes, depth, interval) is the generic crawl part only, with no field extraction.
- **What is worth copying into Garrulus's spec**:
  - from ftr-site-config: `test_url` + `test_contains`, `find_string`/`replace_string` and the file-per-host idea;
  - from Scrapy contracts: yield ranges and required fields per test URL;
  - from Huginn: equal match counts and an expected update period;
  - from RSS-Bridge: `url_pattern` filtering and "follow each item";
  - from Zotero: the generic-first chain and `multiple`.

## 4. Breakage detection

What the projects do in practice:

| Project | Scheduled live tests | What is asserted | Who is told |
|---|---|---|---|
| Zotero | daily all-translator runs (documented; the public dashboard looked empty on 2026-12-09) + PR runs of changed translators | full item snapshot | dashboard, forum reports |
| ftr-site-config | daily | test URL present, host matches, 200, `test_contains` | public results page |
| RSS-Bridge | none | class structure; PR before/after render | users file issues |
| Huginn | per run | `expected_update_period_in_days`, errors | agent marked "not working" |
| Spidermon | per run | JSON-Schema item validation, min items, error rates, previous-run comparisons | Slack, mail, Sentry |

Approaches, roughly from cheapest to most informative:

1. **Transport checks.**
   - HTTP status, redirects to a new host, content type, final URL pattern.
   - A page that is suddenly a login, Cloudflare challenge or parked domain: its title and body match known
     patterns such as "Just a moment", "Domain for sale", "Index of /".
2. **Canary pages.** A pinned old issue or article whose content never changes, with expected values: count of
   articles, one exact title, one DOI or PDF URL pattern.
   - A canary failing while the network is fine is the clearest "the template changed" signal, because the content
     is known not to have changed.
   - Unlike Zotero's snapshots, assert only a few stable facts.
3. **Structural invariants on every run.**
   - Each required selector matches at least once.
   - All per-item selectors match the same count (Huginn).
   - The item count lies in a range (Scrapy `@returns`).
   - The container selector matches exactly one node.
4. **Field validation per item** (Spidermon's schema, Kushmerick's field statistics):
   - the title is 10 to 400 characters, not all caps, and differs from the journal name;
   - the URL is on the expected host and matches a pattern;
   - a PDF link ends in `.pdf` or answers `application/pdf`;
   - years are plausible, DOIs parse, authors look like names, not dates;
   - the share of items failing validation stays under a threshold.
5. **A structure fingerprint.** Hash the skeleton of the region the adapter reads: tag names, ids and classes along
   the paths to the matched nodes, with text and attribute values dropped.
   - A changed fingerprint with still-valid extraction is an INFO (a redesign that the selectors survived).
   - A changed fingerprint with failed checks points to the cause.
   - This is changedetection.io's filter-then-diff idea, inverted to ignore content.
6. **Yield against history.**
   - A small journal publishes 1 to 6 issues a year, so daily zero yield is normal. Measure instead "days since the
     last new item" against the journal's own median gap between issues (Huginn's expected period, learnt per
     source).
   - Alert when the gap exceeds, say, 2× the 90th percentile of past gaps.
   - This is the same as Garrulus's coverage monitor and the dormancy proposals; it also catches ceased journals.
7. **Cross-layer evidence.** If Crossref, OpenAlex or a Plazi treatment shows a new article of the journal that the
   adapter missed, that is a miss. Garrulus's `source_layer_coverage` already counts misses per layer and journal.
8. **Re-induction** (Lerman et al.): propose new selectors from the canary's known values. This is research grade;
   at most a later admin aid ("these selectors now find your canary title").

## 5. Legal and ethical crawling

- **robots.txt, RFC 9309** (<https://www.rfc-editor.org/rfc/rfc9309>, September 2022):
  - Match groups by product token (`Garrulus`), else `*`.
  - The longest matching `allow`/`disallow` path wins (`*` and `$` supported).
  - Follow up to 5 redirects for robots.txt itself. Cache it at most 24 hours.
  - A 4xx means "no restrictions"; a 5xx or unreachable file means **assume complete disallow**. After 30 days of
    errors the crawler may use a cached copy or assume no restrictions.
  - Parse at least the first 500 KiB.
  - `Crawl-delay` is not in the RFC, but it is widely used: honour it as a minimum interval.
  - Java: crawler-commons `SimpleRobotRulesParser` or google/robotstxt-java.
- **EU DSM Directive 2019/790** (<https://eur-lex.europa.eu/eli/dir/2019/790/oj>):
  - Art. 4 permits text and data mining (TDM) for any purpose unless rightsholders "expressly reserved" it "in an
    appropriate manner, such as machine-readable means in the case of content made publicly available online"
    (Art. 4(3)).
  - Art. 3 permits TDM by research organisations and cultural heritage institutions for scientific research on
    lawfully accessed works, and **cannot be overridden by an opt-out**. Garrulus already discusses this in its
    KU route notes.
  - German courts (LG Hamburg, 27 Sept 2024, 310 O 227/23, LAION) have treated a natural-language reservation in
    site terms as possibly "machine-readable". So a crawler relying on Art. 4 should also read the terms of
    publishers it scrapes in depth.
  - Bibliographic facts (title, authors, date, volume, pages, DOI) are generally not protected works. Abstracts and
    full text are, and an issue listing may fall under the sui generis database right if Garrulus extracts a
    substantial part.
  - Name finding over an abstract is TDM. Storing the abstract is reproduction.
- **W3C TDMRep** (TDM Reservation Protocol, Community Group final report, 10 May 2024,
  <https://www.w3.org/community/reports/tdmrep/CG-FINAL-tdmrep-20240510/>; not a W3C standard). It is
  machine-readable in four places, checked in this order with later ones overriding:
  1. `/.well-known/tdmrep.json`: `[{"location": "/directory-b/html/", "tdm-reservation": 1, "tdm-policy": "https://…/policy.json"}]`;
  2. the HTTP headers `tdm-reservation: 1` and `tdm-policy: <url>`;
  3. HTML `<meta name="tdm-reservation" content="1">` and `<meta name="tdm-policy" …>`;
  4. EPUB or PDF XMP `tdm:reservation`.

  The policy (ODRL) can offer a licence. European publishers (STM members, Springer Nature, Elsevier, French
  publishers) have adopted it.
- **IETF AI preferences (aipref)**:
  - Vocabulary: `draft-ietf-aipref-vocab-08` (14 Sept 2026, <https://www.ietf.org/archive/id/draft-ietf-aipref-vocab-08.html>),
    not yet working-group consensus. It defines three flat categories, each `y`, `n` or unknown:
    - `train-ai`: changing the parameters of a generative AI model;
    - `ai-use`: feeding an asset into a generative AI model when the user did not supply it;
    - `search`: "finding assets and linking users to them". This one overrides the others.
  - Attachment: `draft-ietf-aipref-attach-05` (<https://datatracker.ietf.org/doc/draft-ietf-aipref-attach/05/>)
    carries the preferences in a `Content-Usage` HTTP header and a `Content-Usage:` rule in robots.txt, e.g.
    `Content-Usage: train-ai=n`.
  - Garrulus finds names with a non-generative pipeline and links users to the articles, so it is closest to
    **`search`**. It should stop on `search=n` and may ignore `train-ai=n`. The LLM judge measured in M7 is off; if
    it is ever switched on for scraped text, `ai-use=n` would apply.
- **Cloudflare Content Signals** (<https://blog.cloudflare.com/content-signals-policy/>, 2025-09-24): robots.txt
  comment lines `Content-Signal: search=yes, ai-train=no` (and `ai-input`), the default on Cloudflare's managed
  robots.txt. Many small sites behind Cloudflare will carry it. Treat `search=no` as a stop.
- **ai.txt** (Spawning, 2023) and **llms.txt** are not standards. llms.txt is a content offer for LLMs, not a
  permission. RSL ("Really Simple Licensing", <https://rslstandard.org>, 2025) adds licence terms for AI use in
  robots.txt or feeds. Record them; none restricts a search-type, metadata-only crawler.
- **Practice for a respectful metadata-only crawler**:
  - Use a stable User-Agent with contact details, `Garrulus/<v> (+https://www.catalogueoflife.org)`, never a
    browser string.
  - Make one request at a time per host, with an interval of at least 5 to 10 s for small sites (more than OAI's 2 s;
    many run on shared hosting). Honour `Crawl-delay`, `Retry-After` and 429/503 with backoff.
  - Make conditional requests (`If-Modified-Since`, `If-None-Match`).
  - Fetch a TOC daily at most, usually weekly, and article pages once. Fetch PDFs only for open-licensed works or
    where TDM is permitted.
  - Stop on a robots.txt disallow. Record a TDM reservation and an aipref or Content-Signal `search=n`, and keep
    metadata only for that site.
  - Keep a per-site contact or consent record for sites that ask, as for ZOBODAT.

---

## 6. Recommendation for Garrulus

### (a) Declarative adapter spec

Two new layers fit the existing route machinery (`source_route` with `layer`, `config`, status
PENDING/VERIFIED/ACTIVE/BROKEN, `VERIFY_ROUTE`, the coverage monitor, admin notices): `FEED` for generic RSS/Atom
and `SITE` for HTML adapters. The route `config` holds a small pointer:

- `{"feed": url}` for FEED;
- `{"adapter": "<id>", "params": {...}}` for SITE.

Adapters live as YAML files in the repository (`indexer/src/main/resources/sites/<id>.yaml`), reviewed like code and
loaded at start. The same adapter can serve several journals of one platform through `params`. An adapter is an
ordered list of **steps** that turn pages into **work candidates**. The site, URLs and selectors below are
illustrative only, not checked against the real site:

```yaml
id: zoosyst-rossica            # file name; also the harvest_run adapter value suffix
version: 3                     # bump on change; stored with each extracted work
platform: wordpress            # free text: wordpress | drupal | typo3 | google-sites | static | ojs
host: www.zin.ru               # every fetched URL must be on these hosts (plus pdf_hosts)
pdf_hosts: [www.zin.ru]
politeness: { min_interval: 10s, schedule: weekly }   # per-host floor over PoliteHttp's
discover:                      # optional generic probes before any selector is used
  - feed_autodiscovery         # <link rel=alternate>; if found, propose a FEED route instead
  - wordpress_rest             # /wp-json/: use the REST source instead of HTML
  - sitemap                    # robots.txt Sitemap: / /sitemap.xml with lastmod
start:
  url: https://www.zin.ru/journals/zsr/contents.html
steps:
  - name: issues               # a page listing issues
    select: "table.issues a[href]"          # CSS (jsoup); xpath: allowed instead
    url_pattern: "/journals/zsr/[0-9]+_[0-9]+\\.html$"
    fields:
      volume: { from: text, regex: "Vol(?:ume)?\\.?\\s*(\\d+)" }
      year:   { from: text, regex: "\\b(19|20)\\d{2}\\b" }
    follow: { newest_first: true, max: 3, stop_at_known: true }   # live mode: only the newest unknown issues
  - name: toc                  # an issue TOC; each item = one work
    item: "div.article"        # the container; per-item selectors below are relative
    fields:
      title:    { select: "p.title", required: true }
      authors:  { select: "p.authors", split: "[,;]| and " }
      pages:    { select: "span.pages", regex: "(\\d+)\\s*[–-]\\s*(\\d+)" }
      pdf_url:  { select: "a[href$=.pdf]", attr: href, absolute: true }
      doi:      { select: "a[href*='doi.org/']", attr: href, regex: "(10\\.\\d{4,9}/\\S+)" }
      landing:  { select: "a.more", attr: href, absolute: true }
    inherit: [volume, year]    # fields of the parent step
    follow_item:               # optional: read the article page for fields the TOC lacks
      when: "abstract == null"
      use: embedded_metadata   # citation_* / DC / PRISM / JSON-LD / COinS first
      fields:
        abstract: { select: "div.abstract", required: false }
fixes:                         # ftr-site-config's find/replace on raw HTML before parsing
  - { find: "<p class=title><b>", replace: "<p class=\"title\"><b>" }
expect:                        # invariants checked on every run (see c)
  items_per_toc: [3, 40]
  same_count: [title, pdf_url]           # Huginn rule; authors may be missing
  field_rules:
    title: { min_len: 10, max_len: 400 }
    pdf_url: { pattern: "^https://www\\.zin\\.ru/journals/zsr/pdf/" }
  max_invalid_share: 0.2
  issue_gap_p90: learn          # learnt from history; or a fixed duration such as 200d
tests:                         # canaries, run by VERIFY_ROUTE and by the weekly check
  - url: https://www.zin.ru/journals/zsr/2019_28_1.html
    step: toc
    items: [10, 14]
    contains:
      - { title: "A new species of the genus *", pdf_url: "*/zsr_2019_28_1_Ivanov.pdf" }   # glob on values
    absent: [ "Just a moment", "Index of /" ]
  - url: https://www.zin.ru/journals/zsr/contents.html
    step: issues
    items: [40, 400]
```

Design points:

- **Generic first.** For each work the generic extractor runs first: Highwire `citation_*`, DC, PRISM, OG, JSON-LD
  schema.org, COinS, as in Zotero's Embedded Metadata. Selectors only fill what it lacks.
  - A site whose articles carry `citation_*` needs only `steps` that reach them: one `issues` and one `toc` step with
    `select` and `url_pattern`, no `fields`.
  - A site with OJS, WordPress REST or a feed needs no SITE adapter at all; `discover` proposes the better route.
- Output is the same work candidate the OAI and MAGTECH layers produce. Merge and identity follow ADR-0008: a work
  without a DOI is keyed by its landing or PDF URL plus a title key.
  - Lowest `biblioRank`; `accessRank` above OAI when the PDF is open.
- **Fields and follow rules are closed sets.**
  - Fields: `select`/`xpath`, `attr`, `regex` (group 1), `split`, `absolute`, `date_format`.
  - Follow rules: `url_pattern`, `newest_first`, `max`, `stop_at_known`, `next_page`.
  - There is no scripting language in YAML. When the closed set is not enough, write code (b).
- **Modes**, as the route layers have: `LIVE` follows the newest unknown issues; `ONBOARDING`/`BACKFILL` walk all
  issues, subject to `GARRULUS_FIRST_YEAR`.

### (b) When code is needed

Write a Java `SiteAdapter` (an SPI next to the YAML interpreter, so the YAML engine is one implementation) when:

- the list is built by JavaScript or an XHR/JSON call. Prefer calling the JSON endpoint directly to running a headless
  browser; Garrulus should not run Chromium;
- navigation needs state: forms, POST searches, session cookies, ASP.NET `__VIEWSTATE`;
- one record spans several pages in a way `follow_item` cannot express, e.g. authors on one page and the abstract
  in a pop-up endpoint;
- parsing needs real logic: a TOC as one free-text block ("Ivanov I. A new species … // Zoosyst. Ross. 28(1): 1–10")
  that needs a citation parser, a PDF-only issue (one PDF per issue split by GROBID), or non-UTF-8 legacy encodings
  that `fixes` cannot repair;
- a platform recurs: write one Java adapter per platform with YAML `params` per journal, as Zotero does for Atypon or
  HighWire. Candidates: Google Sites (stable markup, no API), a TYPO3 extension used by several German museum
  journals, and Magtech's HTML pages where the RSS is insufficient.

A Java adapter keeps the same `expect` and `tests` blocks in its YAML (the YAML then has `code: <class>`), so the
breakage checks are identical.

### (c) Breakage-check design

There are three levels, all reusing the task queue, `admin_notice` and the coverage monitor.

1. **Every run** (inside the harvest task): transport and challenge-page checks, `expect` invariants, field rules
   and the invalid share.
   - A run whose invariants fail stores nothing new and writes `route.last_error` with the failed rule (e.g.
     `toc: same_count title=12 pdf_url=0`).
   - It does not fail the task blindly: a transport outage defers as now, while a structural failure is a "content
     failure" that counts towards BROKEN.
   - A structural fingerprint (skeleton hash of the matched containers) is stored per step. A change with valid
     output is an INFO line; a change together with failures is attached to the notice.
2. **Canaries**: `VERIFY_ROUTE` runs all `tests` of the adapter.
   - It runs at verification, after every adapter `version` change, and **weekly** from a cron
     (`garrulus.layers.site.canary-cron`) for every ACTIVE SITE route. It costs one or two requests per site and week.
   - A canary that fails twice in a row while its host answers 200 marks the route BROKEN.
   - It writes an `admin_notice` `ADAPTER_BROKEN` naming the adapter id, version, failed test, rule, expected and
     found values, and the fingerprint diff, with a link to the route page.
   - HTTP failures (DNS, 4xx/5xx, a challenge page) are reported apart, as `SITE_UNREACHABLE` (ftr-site-config's
     separation of HTTP fails and content fails), because a site moving or dying needs a different action from a
     template change.
3. **History** (`COVERAGE_CHECK`):
   - **Staleness**: no new work for longer than `issue_gap_p90` × 2, learnt from the journal's own works. A journal
     with fewer than four issues seen uses a fixed 400 days.
   - **Misses**: works of the journal found by another layer that the adapter never sighted.
   - Staleness with passing canaries suggests a ceased journal or a moved "current issue" page, and feeds the
     existing dormancy proposal. Staleness with failing canaries is an adapter problem. The notice says which.

Also:

- A CI test runs each YAML's `tests` against **stored HTML fixtures** (the canary pages saved when the adapter was
  written, under `indexer/src/test/resources/sites/<id>/`). Adapter logic is then tested offline in `mvn verify`.
- A dev command `ADAPTER_CHECK {"adapter": id, "live": true}` runs them live and diffs against the fixture, the
  equivalent of `scrapy check` and RSS-Bridge's before/after render.
- The admin page lists SITE routes with the last canary result, last new work, fingerprint age and `version`.

### (d) Reuse

- **Zotero translation-server: do not run it.** It is a Node service with Chrome-like defaults and no robots
  handling, and it yields little on Garrulus's target sites. Garrulus already reads OJS (OAI), Crossref, OpenAlex and
  Europe PMC. It could serve as a one-off *admin aid*: "what does Zotero get from this URL?" while writing an
  adapter, run locally in Docker. Running it unmodified as a separate service would be AGPL-compatible should that
  change.
- **Port ideas, not code**:
  - Embedded Metadata's field map and precedence (`citation_*` before PRISM before DC; per-author tags;
    `citation_firstpage`/`lastpage`; `citation_pdf_url`) as a Java `EmbeddedMetadata` extractor of a few hundred
    lines;
  - COinS and JSON-LD readers;
  - the `"multiple"` test form;
  - the generic-then-delta chaining.
  - Do not copy translator JavaScript or test fixtures (AGPL).
- **ftr-site-config: take the format ideas.** The `test_url`/`test_contains` pairing, `find_string`/`replace_string`,
  the file-per-host convention and the daily public test report. Its data (article bodies of news sites) is
  irrelevant. It is CC0 should any rule ever help (e.g. for an HTML galley body).
- **RSS-Bridge: take `XPathAbstract`/`CssSelectorBridge`** as confirmation that list sites fit five or six selectors
  (item, title, URI, author, timestamp, enclosure) plus a URL filter. Also take its lesson: without scheduled live
  tests, 554 bridges rot and the users find out. Its bridges are for social and news sites; none is worth importing.
- **Huginn and Scrapy**: take equal match counts, the expected update period, `@returns` ranges and `@scrapes`
  required fields, all of which appear in the spec above.
- **Libraries**: jsoup (HTML, CSS, XPath), a small StAX feed parser of Garrulus's own (ROME is dormant),
  crawler-commons for robots.txt and sitemaps, and Jackson for JSON-LD.
- **First, before any HTML adapter**: add robots.txt (RFC 9309, cached 24 h, 5xx = disallow), `Crawl-delay`,
  TDMRep and `Content-Usage`/`Content-Signal` checks to `PoliteHttp` for non-API hosts. Record the outcome per host,
  so that the admin sees why a site is metadata-only or skipped.
