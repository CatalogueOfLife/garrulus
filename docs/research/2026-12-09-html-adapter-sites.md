# HTML adapters for 20 journals without API, feed, OAI-PMH or DOIs

Survey of 2026-12-09. Input: `html20h.tsv` (20 journals classified HTML_ADAPTER). Every fetch used plain `curl` with
User-Agent `Garrulus/0.1 (+https://www.catalogueoflife.org)`, at most about 6 requests per site, 2 s apart. I did not
spoof a browser and did not retry a refusal. I did not fetch smuggled.com/herp.net, cernuelle.com, zootax.com.cn or
zobodat.at. For Studies and Reports, curl failed TLS verification, so I read its pages through WebFetch (rendered as
markdown: the structure there is inferred, not tested). I tested every CSS selector given as **tested** with
BeautifulSoup/soupsieve on the fetched page. "Fill" means entries with a non-empty value / all entries.

None of the 20 has an open licence, so every adapter's full text is closed. It goes through the spool and is purged
after the finder runs, and only titles, abstracts, derived data and snippets are kept. EU DSM Art. 4 permits TDM unless
rights are reserved in a machine-readable way. That makes `robots.txt`, `tdm-reservation` meta/headers and
`/.well-known/tdmrep.json` the check each adapter must run, and only Entomotaxonomia's platform shows a reservation.

---

## 1. Acta Musei Moraviae, Scientiae Biologicae (ammbiol.com), TYPO3

1. **Entry point**: `https://www.ammbiol.com/contents-on-line/latest-issues/` holds 2 tiles: the newest issue and
   the newest supplement. The tile selector is `div.product-list div.product`, with link `div.title a@href` (slug
   `/acta-musei-moraviae-<vol>-<no>-<year>/`, supplements named by title) and label `div.subtitle` ("Scientiae
   biologicae 110/1-2 2025", "Supplement of Volume 110, 2025"). The full archive is `/contents-on-line/archive/`, with
   41 tiles from 85/1 (2000) to now and no pagination. The same selector works there, but its links are
   `/detail/?tx_odcatalog_show[product]=<id>&...&cHash=...`. The product id (375, 377, ...) is a stable numeric key.
   The newest item is the first tile, or the highest product id.
2. **Issue page** (one entry per article), `div.articles ul.list > li` (**tested**, 7/7 on 110/1-2):
   - title `h3`, authors `h4` (comma-separated)
   - PDF `div.files a[href$=".pdf"]@href` (`/fileadmin/user_upload/<NN><Author>_AMMSciBiol<vol>_<no>.pdf`)
   - full abstract `div.full-text p.complete`, with a truncated copy in `p.short`
   - issue citation and date: `div.description h6` ("Volume 110, Number 1-2, 2025<br>Published on 31 December, 2025")
   - fill: title, authors, PDF and abstract 7/7. There are no pages, no DOI, no article pages and no italics (plain
     text). Some titles are bilingual: "English [Czech]".
3. **Article page**: none. No citation_*, Dublin Core or JSON-LD.
4. Plain GET works, UTF-8, no JavaScript needed ("Read more" only toggles CSS). No pagination.
5. **Change detection**: no Last-Modified or ETag (`cache-control: max-age=0`) and no sitemap (404). Fingerprint the
   set of tile links on latest-issues, or the archive's product ids.
6. **Breakage**: `div.articles li` returns 0, or there are fewer than 4 entries. h3 or h4 empty in more than 10%. The
   PDF href does not match `/fileadmin/.*\.pdf`. No `p.complete`. The archive count goes down.
7. No robots.txt (404); meta robots is index,follow. "© ... All rights reserved", free PDFs, no TDM reservation. Two
   numbers a year, merged into one double issue in December, plus about one monograph supplement a year.
8. **Pattern**: listing → issue page with article elements (child selectors). Abstracts make it useful without the PDF.

## 2. Australasian Journal of Herpetology (smuggled.com / herp.net): REFUSES AUTOMATED CLIENTS

Not fetched. The earlier pass got `406 Not Acceptable` (mod_security) for a non-browser User-Agent. From the earlier
pass's copy (`ajhip.html`, ISO-8859-1): `AJHIP1.htm` lists issues newest first as `a[href*="AJH-I"][href$="-Split.htm"]`
(`https://www.smuggled.com/AJH-I<NN>-Split.htm`). The link text holds the date and a description ("Issue 80 published 1
August 2025, with several papers naming ..."). The issue pages, with per-paper PDFs, were not inspected. An adapter
would be easy (pattern: listing → issue page), but it **must not be built without the owner's consent or an
allow-listed User-Agent**. Irregular, about 3 issues a year, with many new names (controversial: ICZN Case 3601).

## 3. Taiwania (taiwania.ntu.edu.tw), custom IIS site with Airiti DOIs

1. **Entry point**: `/allissues` builds its list in JavaScript from an inline literal
   `issues={"2026":[{"year":2026,"vol":71,"issue":"1","page1":"1","page2":"208"},...]}` (regex `issues=(\{.*?\});`
   then JSON). The only static link is the current issue, `/issue/71/4` (`a[href^="/issue/"]`, also on the homepage).
   Issue URL pattern: `/issue/<vol>/<no>`. The newest issue is the max (vol, issue) in the JSON or the static link.
   The homepage also lists the current issue's articles (`a[href*="/abstract/"]`, 32 links).
2. **Issue page** `/issue/71/4`: the articles are a **flat run of siblings** inside `#browse-art`, separated by
   `p.line`, with no wrapper per article. For each article:
   - type: `p > b` ("RESEARCH PAPER")
   - title: `p:has(> a[href^="/abstract/"])` (**tested**, 25/25), keeping `<i>`
   - authors: the next `p > i`
   - date and pages: the next `p` ("Published on: 2025  August 06", "Page: 585-590", "DOI: 10.6165/tai.2025.70.585")
   - links: `a[href^="/abstract/<id>"]`, PDF `/download/tai.<year>.<vol>.<page>.pdf/<id>/issue`, appendix
     `/pdf/tai.<y>.<v>.<p>.a.pdf`
   - selectors need a "group siblings from marker to marker" primitive. **Better**: take only the article ids from the
     issue page and fetch the per-article **RIS export** `/citation/ris/tai.<year>.<vol>.<page>.pdf/<id>`. It gives
     `AU` (one per author), `TI` and `AB` (with `<i>` italics), `PY`, `DA` (ISO date), `VL`, `IS`, `SP`, `EP`, `UR`
     and `DO`. It is served as text/html but is plain RIS. BibTeX and EndNote exports also exist.
3. **Article page** `/abstract/<id>`: no citation_*, DC or JSON-LD. Visible text sits in `#top_left p`, with the PDF
   button `input.pdfdownload[file][fileid]`. The RIS export is the structured route.
4. Plain GET works, UTF-8, IIS. Only the issue list needs the inline-JSON trick. No pagination. Article ids are
   sequential (2112, 2113, ...), and articles appear online with dates months before the issue closes, so re-read the
   current issue weekly.
5. **Change detection**: no Last-Modified or ETag, and no sitemap (404). Watch the max abstract id on the homepage or
   current issue, the static `/issue/` link and the inline JSON's last entry.
6. **Breakage**: the inline `issues=` literal is not found or does not parse. Fewer than 10 abstract links in the
   current issue. The RIS lacks `TI`, `AU` or `DO`. The DOI does not match `10.6165/tai\.\d{4}\.\d+\.\d+`.
7. robots.txt `Disallow:` (empty, allow all). Open access, "Copyright Taiwania Editorial Office. All rights reserved",
   no CC licence, no TDM reservation. Quarterly, about 25 to 30 papers an issue. The Airiti DOIs are not in Crossref.
8. **Pattern**: listing → issue page → per-article citation export (RIS). The work key is the Airiti DOI.

## 4. Studies and Reports, Taxonomical Series (sar.fld.czu.cz), university CMS

1. **Entry point**: `https://sar.fld.czu.cz/en/r-13596-published-volumes` lists 36 issue pages newest first, each a
   heading link (`h3 a`, per WebFetch). Its hrefs are `/en/r-13596-published-volumes/<slug>.html`. **The slugs are
   irregular**: "Vol. 21, No. 2, 2025" is `vol-20-no-2-2024-1-1.html`. Follow the links and read the volume and issue
   from the link text (`VOL\.\s*(\d+),\s*NO\.?\s*([\d-]+),\s*(\d{4})`), never from the slug. The newest is the first
   link.
2. **Issue page**: one entry per article. Each holds authors in caps ("BULIRSCH P. & MAGRINI P."), the title and the
   first page, with a PDF icon link. The PDF href is
   `/cache/article-data/SaR/Published_volumes/<year>-<no>/<first>-<last> <Author> press.pdf` (spaces encoded as `%20`),
   so the page range comes from the file name. No abstract, DOI or article page. The page shows a date stamp
   ("7.10.2026"), and a sidebar "Další články v rubrice" links other issues. **Selectors not verified** (no raw HTML).
   Anchor on `a[href*="/cache/article-data/SaR/Published_volumes/"]` and read the entry's text block around it.
3. No article pages.
4. **curl fails TLS verification** ("unable to get local issuer certificate": the server presents an incomplete
   chain). The earlier pass had a TLS timeout. Java's HttpClient will probably fail the same way. Test it on the VM.
   Fixing it would take the missing intermediate in the trust store or a request to the CZU webmaster. It is never a
   reason to switch verification off.
5. **Change detection**: the set of issue links on the listing page.
6. **Breakage**: the PDF anchor count on the newest issue is below 5. Link text that does not parse as
   `VOL. n, NO. m, yyyy`. The PDF name does not start with `\d+-\d+`.
7. robots.txt not read (TLS). No licence stated, free PDFs. Two issues a year, about 15 to 20 papers each, many
   new-species papers (Coleoptera). The ISSN to add is 1805-5648.
8. **Pattern**: listing → issue page with article entries (anchor-based). Text comes from the PDF only.

## 5. Entomotaxonomia (cjournal.hep.com.cn/2095-8609), HEP cjournal platform (Magtech-built)

1. **Entry point**: `/2095-8609/CN/current` (the newest issue, "2026年, 第48卷, 第1期 刊出日期：2026-01-25" in
   `h3.latest-issue`). The previous issue is `div.j-sx a` (`/2095-8609/CN/<year>/<vol>/<issue>`). The archive is
   `/CN/archive_by_years`.
2. **Issue page**: one `li` per article, `li.noselectrow[id^="art"]` (**tested**, 12/12). The `<li>`s are unclosed,
   so lxml nests them; use child combinators:
   - title and link: `div.article-l > div.j-title-1 > a` (`/2095-8609/CN/<19-digit id>`), 12/12
   - citation: `div.article-l > div.j-volumn-doi > span.j-volumn` ("2026, 48(1): 1-6."), 12/12
   - authors: `div.j-author` is empty (0/12), so they come from the article page.
3. **Article page**: full `citation_*` meta (title, author ×n, volume, issue, firstpage, publication_date `2025/07/25`,
   abstract, abstract_html_url `.../CN/Y2025/V47/I03/232`, pdf_url `.../CN/PDF/Y2025/V47/I03/232`, language zh,
   keywords), `og:*` and **JSON-LD** `ScholarlyArticle` (headline, author, datePublished, abstract, isPartOf). This is
   a generic "citation meta" extractor, with no selectors needed. Titles and abstracts are in Chinese with Latin
   names inside.
4. Plain GET works, UTF-8. The server is Tengine and sets an Alibaba Cloud WAF cookie (`acw_tc`), so a challenge
   could appear under load. Keep the rate low.
5. **Change detection**: `sitemap-recent.xml` covers every HEP journal (2,402 URLs in 2 weeks) and has none for this
   journal. The per-journal sitemap `/sitemaps/2095-8609/CN/sitemap-1.xml` has exactly 1 URL, so it is useless.
   Fingerprint the article ids on `/CN/current`.
6. **Breakage**: no `li.noselectrow`. `citation_title` is missing on article pages. The current issue's date stops
   moving.
7. robots.txt allows all. **TDM**: today's article and current pages carry no `tdm-reservation`. The platform's
   error template (served for `/.well-known/tdmrep.json`, HTTP 500) does carry `<meta name="tdm-reservation"
   content="1">` and `robots NOARCHIVE`, and the earlier pass reported it on pages. Treat TDM as reserved until HEP
   says otherwise: metadata only, after clearance. Quarterly, about 12 papers an issue, mostly new taxa. The site's
   latest issue is 48(1), January 2026.
8. **Pattern**: Chinese platform (HEP/Magtech): issue list → article pages with citation_* and JSON-LD.

## 6. Folia Conchyliologica (cernuelle.com): REFUSES AUTOMATED CLIENTS

Not fetched. The earlier pass got 403 for a non-browser User-Agent (`cern.html`). There is no adapter without the
publisher's consent. Asking the publisher to deposit on Zenodo would serve better (the BLR layer would then pick it up).

## 7. Bishop Museum Occasional Papers (hbs.bishopmuseum.org/PUBS-ONLINE/bmop.html), static IIS page

1. **Entry point and issue page in one**: `bmop.html` (248 KB, UTF-8 with BOM) holds every volume since 1898, **oldest
   first, newest at the bottom**. Single-paper volumes are `<p><strong>Volume N</strong>. Title.—Authors. Pp. x-y. [
   <a href="pdf/opN.pdf">pdf</a> ] [published online D Month YYYY]</p>`. Multi-paper volumes are one `<p>` whose
   papers are separated by `<br />`, each starting "- ", with PDFs `pdf/opNNNpX-Y.pdf`.
2. **Entries are text segments, not elements**. Anchor on `a[href^="pdf/op"]` (860 links), split each `<p>` at `<br>`
   and parse the segment with a regex:
   `^(?:Volume\s+(\d+)\.\s*)?-?\s*(?P<title>.+?)\s*[—–]+\s*(?P<authors>.+?)\s+Pp?\.\s*(?P<pages>[\dxivlc]+(?:\s*[-–]\s*[\dxivlc]+)?)\.?.*?\[\s*pdf\s*\]\s*(?:\[published online (?P<date>\d{1,2} \w+ \d{4})\])?`.
   It matches 390 of 858 segments, and every recent entry. Pre-1950 entries use ". " instead of "—", so run it on new
   segments only (diff by PDF URL). Titles keep `<em>`. There are no abstracts, DOIs or article pages, and the
   multi-paper volume number comes from the enclosing `<strong>`.
3. No article pages. The text comes from the PDF.
4. Plain GET works. One page, no pagination, no JavaScript. Strip the BOM.
5. **Change detection**: very good. Static file with `Last-Modified` (Thu, 19 Nov 2026) and a strong ETag, so a
   conditional GET suffices. The work key is the PDF path.
6. **Breakage**: the PDF link count goes down. The regex matches fewer than 90% of segments added since the last run.
   A new segment has no "published online" date.
7. No robots.txt (404). Free to read, no licence. About 5 to 15 PDFs a year, appearing paper by paper (vol. 176 grew
   from April to October 2026). Many nomenclatural notes (Diptera).
8. **Pattern**: single cumulative page, entries as text segments (regex over segments).

## 8. Palaeontos (palaeontos.be), hand-made static HTML

1. **Entry point**: `https://www.palaeontos.be/`, a table grid of 3 tiles per row. Detail links are
   `a[href$=".html"]` matching `^(\d+)/det\1\.html$` (`36/det36.html` ... `1/det1.html`). There is also a second
   series, `c<NN>/detc<NN>.html`, plus `p<N>/pf<N>.html`. Newest = the highest NN. Each tile shows
   "PALAEONTOS 36", authors in `<u>` and "2025. Title. 181 pages, 69 plates."
2. **Detail page** (one work per volume): `td.tekst h1` ("PALAEONTOS 36"). `td.tekst h2` holds "AUTHORS, YEAR.
   Title. N pages, M plates." then `<u>Zusammenfassung:</u>` (or Abstract) and the abstract text, which often names
   the new taxa. Split the h2 text at the `<u>` label. Also price and ISSN.
3. No metadata tags.
4. Plain GET works. **Encoding trap**: both pages declare `<meta charset="utf-16">` but are UTF-8, and the HTTP
   Content-Type has no charset. A parser that believes the meta produces garbage (the WHATWG rule maps a UTF-16 meta
   to UTF-8, but not every library follows it). Force UTF-8 in the adapter.
5. **Change detection**: Apache `Last-Modified` and ETag on the index (24 Nov 2026), so a conditional GET suffices.
6. **Breakage**: no `NN/detNN.html` link above the last seen. The detail page lacks `h2`. Mojibake (U+FFFD or "Ã").
7. No robots.txt (404). Print monographs for sale, no licence, no PDFs. About one volume a year. Abstract-only
   records.
8. **Pattern**: listing → detail page (one work per volume).

## 9. Xenophora Taxonomy (xenophora.org), AssoConnect society site

1. **Entry and only page**: `/page/3613280-xenophora-taxonomy`, a cumulative alphabetical list of articles. About 172
   `li` items in several `ul`s (the first `ul` holds 100). Each is "Author (Year). Title. *Xenophora Taxonomy.* N:
   pp." The newest number is the max N.
2. **Entries**: `li` whose text matches `Xenophora Taxonomy\.?\s*(\d+)\s*:` (**tested**, 172 items). Fields by regex
   `^(?P<authors>.+?)\s*\((?P<year>\d{4}[a-z]?)\)\.\s*(?P<title>.+?)\.?\s*Xenophora Taxonomy\.?\s*(?P<no>\d+)\s*:\s*(?P<pages>[\d\s-]+)`
   (96/100 in the first list). Titles keep `<em>`. No links, abstracts or PDFs. Issue 48 has 6 entries, and one item
   cites "162" (a typo, which a sanity check should flag).
3. None.
4. Plain GET works, UTF-8, 173 KB of page chrome around the list.
5. **Change detection**: no Last-Modified or ETag, the `feed.xml` is empty, and `sitemap.xml` is listed. Fingerprint
   the set of (no, first page, author) keys. The list is updated about once a year.
6. **Breakage**: the count of matching `li` goes down. The regex hit rate falls below 90%. The max issue number stops
   at the current one for more than 18 months.
7. robots.txt disallows `/ajax`, `/services`, `/infos` and others, but not `/page`. PDFs are for members only
   (personal use), print. About 6 articles a year. Citation-level (title-only) records only.
8. **Pattern**: single cumulative page, citation list items (regex).

## 10. Sandakania (forest.sabah.gov.my/sandakania/), WordPress and Elementor, Google Drive PDFs

1. **Entry and only page**: `/sandakania/`, 27 issue tiles. Selector `div.elementor-widget-image figure.wp-caption`
   (**tested**, 27/27): label `figcaption` ("No.27 Dec 2025"), link `a[href*="drive.google.com"]@href`
   (`https://drive.google.com/file/d/<id>/view`). Newest = the highest "No.N".
2. One whole-issue PDF per issue. No article list, titles or authors.
3. None.
4. The page is static (530 KB of Elementor), UTF-8. The PDFs are Google Drive files (`/uc?export=download&id=<id>`,
   with a virus-scan interstitial for big files). That is fragile and outside the site's control.
5. **Change detection**: WordPress REST `GET /wp-json/wp/v2/pages/77765?_fields=modified_gmt` gives
   `2026-05-11T02:58:07` (but No. 27 is dated Dec 2025, so edits lag), or the set of figcaptions.
6. **Breakage**: the figure count goes down. A figcaption does not match `No\.\s*\d+`. The Drive link pattern
   changes.
7. robots.txt allows all (Yoast). Copyright Sabah Forestry Department. Two issues a year. IPNI already indexes the
   names.
8. **Pattern**: whole-issue PDF only (on Google Drive), with WordPress REST as the change signal.

## 11. Zoological Systematics (zootax.com.cn), Magtech: REFUSES AUTOMATED CLIENTS

Not fetched. Per the earlier pass, plain clients get 403 and only a browser User-Agent passes, so it refuses automated
clients. The Magtech RSS feeds (`/EN/rss_dqml_2095-6827.xml`) answer a 404 page with status 200. There is no adapter
without the editorial office's consent. Ask them to fix the RSS, which the existing MAGTECH layer would then read.

## 12. Hong Kong Entomological Bulletin (hkentsoc.org), RapidWeaver and an Apache directory

1. **Entry point**: `http://hkentsoc.org/publications/index.html`. Issue links are `a[href*="/publications/page"]`
   with text "YYYY Volume v(n)" (`../publications/page59/page59.html` = 2026 18(1)). Mind other publications (books)
   with the same href pattern, and filter on `Volume`. Newest = the max (year, vol, no).
2. **Issue page** (6 KB): links to PDFs in `https://hkentsoc.org/bulletin/`. "Entire Issue" plus one link per paper,
   whose text is "Authors. Title". In 2025-26 every per-paper link points to the whole-issue PDF
   `HKEB18(1)April_2026.pdf`. Entry: `a[href*="/bulletin/"][href$=".pdf"]` whose text is not "Entire Issue".
3. None.
4. Plain GET over http (https also serves the PDFs), Apache 2.2. The directory listing
   `http://hkentsoc.org/bulletin/` (`ul li a`, ISO-8859-1) names every PDF:
   `HKEB<v>(<n>)[<Mon>_<year>][_<topic>_<author>].pdf`.
5. **Change detection**: `Last-Modified` and ETag on the index and issue pages (30 Apr 2026). A new file in the
   directory listing is the cheapest signal.
6. **Breakage**: no "Volume" link newer than the last seen after 9 months. The listing loses files. Issue page links
   that are not PDFs.
7. No robots.txt (404), no licence. Two issues a year, 1 to 5 papers each, often new species.
8. **Pattern**: listing → issue page with article links, but recent issues are whole-issue PDFs.

## 13. Koleopterologische Rundschau (kr.coleoptera.at), Rails

1. **Entry point**: `https://kr.coleoptera.at/volumes` lists volume tiles, `a[href^="https://kr.coleoptera.at/volumes/"]`
   (`/volumes/38` = vol. 96/2026, 37 = 95/2025, ...). Newest = the max id. The volume label is in the cover file name
   (`KOR_96_Cover.jpg`) and in the volume page's `h1`/`h2` ("Volume 96").
2. **Volume page** (one entry per article): `ul > li > article` (**tested**, 26 entries, of which 25 are papers and
   one is "Front matter"):
   - heading: `div.font-bold` holds "M. BALKENOHL: On a collection of scaritine beetles ... (Coleoptera: Carabidae:
     Scaritinae), pp. 1−19". Split it with
     `^(?P<authors>[^:]+?):\s*(?P<title>.+?),\s*pp?\.\s*(?P<pages>\d+(?:\s*[−–-]\s*\d+)?)\s*$` (25/25 papers). Note the
     U+2212 minus sign.
   - PDF: `a.btn[href*="/rails/active_storage/blobs/redirect/"]` (`.../BD_96_02_Balkenohl.pdf?disposition=inline`,
     which redirects to signed storage)
   - abstract: `div.trix-content` (19/26 filled; papers appear during the year and abstracts may follow). No
     italics markup, no DOI.
3. No article pages and no metadata tags.
4. Plain GET works, UTF-8, Turbo but server-rendered. Volume 96 grows through 2026, so re-read the current volume
   page.
5. **Change detection**: a weak ETag, probably different on every request (the page embeds a per-request CSRF
   token), and no Last-Modified. Fingerprint the PDF blob keys or entry headings.
6. **Breakage**: fewer than 2 `article` elements. The heading regex fails on more than 10%. The PDF href pattern
   changes. Abstract fill drops sharply on old volumes (they should be stable).
7. robots.txt has no rules. Hybrid model, no licence stated. Annual volume, about 25 papers, many new species. The
   ZOBODAT copy is off limits.
8. **Pattern**: listing → issue page with article elements, heading split by regex. The best HTML target in the set.

## 14. Belgian Journal of Entomology (srbe-kbve.be), Drupal 7

1. **Entry point**: one page per year, `/cm/belgian-journal-entomology-<yyyy>`, linked from the site menu
   (`a[href^="/cm/belgian-journal-entomology-"]`, 1999 to 2026, plus a 1999-2008 page). The newest is the max year.
   Probe `<yyyy+1>` from December.
2. **Year page**: inside `div.field-name-body div.field-item`, each article is a pair of `h3` siblings, newest first:
   - `h3` "BJE 2026 vol. 165 - Jérôme Constant" (regex `BJE (\d{4}) vol\. (\d+) - (.+)`: year, number, authors)
   - the next `h3` holds the title (with `<em>`), "(17pp)" and `a[href$=".pdf"]`
   - entry anchor: `div.field-name-body h3:has(a[href$=".pdf"])` (**tested**, 4/4), with the authors from the
     previous `h3` that matches "BJE". Empty `h3`s and `p`s are interspersed, so skip them.
   - PDF `/cm/sites/default/files/publications/BJE/BJE%202026/BJE_165_<...>.pdf`. No abstract or DOI.
3. No article pages. Each "volume" is one article.
4. Plain GET works, UTF-8. No pagination.
5. **Change detection**: `Last-Modified` is the time of the request and the ETag is dynamic, so both are useless. The
   site RSS lists pages, not articles. Fingerprint the set of `vol. N` numbers on the current year page.
6. **Breakage**: no h3 with a PDF on the current year page after the year's first issue. The "BJE yyyy vol. n" regex
   fails. The menu loses year links.
7. robots.txt is the standard Drupal one. Open access, no licence (the BLR copies are CC0/none). 4 to 10 numbers a
   year. The BLR layer already has 2025, about 5 months late. The adapter is for timeliness.
8. **Pattern**: per-year cumulative page, entries as sibling pairs.

## 15. Boletín Nakari (sites.google.com/view/nakari), Google Sites

1. **Entry point**: `/view/nakari/home/volúmenes-disponibles` lists 42 links (each issue twice, nav plus body), with
   hrefs `/view/nakari/home/volúmenes-disponibles/vol-<v>-(núm|número)-<n>-<yyyy>` (**inconsistent slugs**) and text
   "Vol. 37 núm. 3 (2026)" (also "Vol, 36", "vol 32", "núm 2"). Follow the links and parse the text with
   `[Vv]ol[.,]?\s*(\d+)\s*n[úu]m(?:ero|\.)?\s*(\d+)\s*\((\d{4})\)`.
2. **Issue page**: the static HTML has the text: title (upper case, with italic Latin names split into separate
   blocks) then authors, repeated per article. Google Sites class names are generated (obfuscated), so there are no
   stable selectors. Small caps are split into one span per letter run ("G UTIÉRREZ -G UTIÉRREZ"), so text joins break
   words. **The Drive file ids of the embedded PDFs are not in the static HTML** ("Embedded Files" is loaded by
   JavaScript, `drive.google.com/viewer/main`).
3. None.
4. Titles and authors can be read without JavaScript, but not reliably split. **The PDFs need JavaScript rendering**
   or the Drive API.
5. **Change detection**: `cache-control: no-store`, no headers or feeds (`/feeds` is disallowed). The page carries a
   publish epoch in `WIZ_global_data` (`[1796426542,...]` = 2026-12-04), which is undocumented. Fingerprint the issue
   link set.
6. **Breakage**: no new issue link for 6 months (3 issues a year). Hard to detect anything finer, because the page has
   no structure.
7. Google robots: `Disallow /feeds`, `/*/_/`. No licence. Three issues a year, cacti and succulents, new species in
   titles. IPNI indexes it.
8. **Pattern**: Google Sites page with Drive PDFs. Not declarative. Manual entry, or a request for the PDFs on
   Zenodo, is better.

## 16. International Rock Gardener (srgc.net), ASP on IIS, whole-issue PDFs

1. **Entry and only page**: `https://srgc.net/international_rock_gardener.asp`, a month × year grid (rows are months,
   columns are years since 2010) holding all 204 issues. Links are `a[href^="documents/irg/"][href$=".pdf"]` with text
   "IRG 202". The hrefs carry an upload timestamp and **spaces**: `documents/irg/261130113607IRG 202.pdf`, so URL-encode
   them. Newest = the max IRG number (number = months since Dec 2009). The "year selector" is a POST form and is not
   needed. `documents/irg/IRG-Index.pdf` is a cumulative article index (PDF), which could give article titles.
2. No per-article entries in HTML.
3. None.
4. Plain GET works, one page, no pagination. The text is in the monthly PDF (photo-heavy magazine).
5. **Change detection**: no Last-Modified or ETag. Use the max IRG number (monthly).
6. **Breakage**: no new IRG for 2 months. The link pattern changes. Non-PDF responses.
7. robots.txt `Disallow: /PHPWebAdmin/*` only. © SRGC, no licence. Monthly, with new species descriptions as articles
   inside.
8. **Pattern**: whole-issue PDF only, listing grid. Article splitting needs PDF parsing (code).

## 17. Die Orchidee, e-paper (orchidee.de), WordPress

1. **Entry and only page**: `https://orchidee.de/e-paper/`, a static table `table#myTable.ePaperTable` with 147 rows,
   newest first. Columns: Name (linked PDF), Year, Month, (empty), DNB link.
   - row `table#myTable tbody tr` (or `tr:has(td)`)
   - title `td:nth-of-type(1)` and PDF `td:nth-of-type(1) a@href`
     (`/wp-content/uploads/Dendrobium-lofeliae-eine-neue-Art-von-den-Philippinen.pdf`)
   - year `td:nth-of-type(2)`, month `td:nth-of-type(3)`
   - DNB `a[href*="d-nb.info"]@href` (a stable persistent id, usable as a work identifier)
   - one PDF per article. Authors are only inside the PDF.
2. Same as 1.
3. None. The DNB record (d-nb.info) has metadata, including authors.
4. Plain GET works, UTF-8.
5. **Change detection**: WordPress REST `GET /wp-json/wp/v2/media?mime_type=application/pdf&orderby=date` (X-WP-Total
   534) shows new PDFs with `date_gmt`. It also lists colouring templates and magazine sample articles, so use it only
   as a trigger and the table as the filter. The page's ETag and Last-Modified were absent.
6. **Breakage**: `#myTable` missing or fewer rows than before. Year or month not numeric. A media item newer than the
   table's newest row for more than 14 days.
7. robots.txt `Disallow: /wp-admin/`. Free download, no licence. About 5 to 10 new descriptions a year, irregular.
8. **Pattern**: single cumulative table (and WordPress REST media as the change signal).

## 18. Avonia (fgas-sukkulenten.de), static HTML, print

1. **Entry point**: `/pubs/avonia.html` links `avonia<NNN>.html` newest first (133 = 44:3 (2026)). The site navigation
   is built by JavaScript (`<nav id="myHeader">` is empty), but this overview page is static. Newest = the max NNN.
   Alternative: probe `avonia<last+1>.html` (404 today for 134).
2. **Issue page** (3.6 KB): `article#rightWin dl` holds `dt` (authors, "Pfendbach, Edwina") and `dd` (title, with
   `<em>`). Entry = (`dt`, following `dd`) pairs. Issue label in `h1 li` ("Avonia 133 | 44:3 (2026)"). No pages,
   abstracts or PDFs.
3. None.
4. Plain GET works, UTF-8, static.
5. **Change detection**: Apache `Last-Modified` and ETag on the overview (6 Oct 2026), so a conditional GET suffices.
6. **Breakage**: `dt` and `dd` counts differ. No `dl`. The overview's max number goes down.
7. No robots.txt (404); meta robots index,follow. Print for members, © FGaS. Quarterly. Title-only records
   ("Bulbine pondoensis, eine neue Art ...").
8. **Pattern**: listing → issue page with article entries (dt/dd pairs). Title-only.

## 19. Beetles World (frankfiedler.com), WordPress

1. **Entry point**: WordPress REST `GET /wp-json/wp/v2/pages?parent=1268&orderby=date&_fields=id,date_gmt,modified_gmt,link,title,content`
   (1268 = "Beetles World" page; the search variant `?search=Beetles%20World` gives the same issue pages). Links follow
   `/literature/lucanidae/beetles-world/beetles-world-no-<NN>/`, and `date_gmt` is the publication date (No. 27:
   2025-10-30). Newest = the latest `date_gmt`.
2. **Issue page** (`content.rendered`): one whole-issue PDF in `figcaption a[href$=".pdf"]`
   (`/wp-content/uploads/Beetles_World_27_2025_<hash>.pdf`). The articles are `p[style*="justify"]` paragraphs
   separated by `<p>______</p>` rules, each followed by `p:has(strong)` "Key words: ...". **Title and summary share one
   paragraph** ("Remarks on the genus Falcicornis (Coleoptera, Lucanidae). The new taxa ... are described"). There are
   no authors or pages. The key words list the new names.
3. None.
4. REST JSON, UTF-8, no HTML scraping needed.
5. **Change detection**: REST `date_gmt`/`modified_gmt`. The site `/feed/` carries blog posts only (last 2020).
6. **Breakage**: the REST API is closed (401/404). The page count goes down. No separator paragraphs. No PDF in
   `figcaption`.
7. robots.txt `Disallow: /wp-admin/`. "All rights ... belonging to the publisher", free PDF. About one issue a year
   (4 papers), all new Lucanidae taxa.
8. **Pattern**: WordPress REST pages, then a whole-issue PDF with summaries split by separators.

## 20. Beiträge zur Araneologie (joergwunderlich.de), static personal site

1. **Entry and only page**: `https://joergwunderlich.de/`. Volume PDFs are
   `a[href^="Downloads/Beitr._Araneol._Band_"][href$=".pdf"]`, named `Beitr._Araneol._Band_<N>_(<YEAR>)[_<pages>|_Farbteil].pdf`
   (vol. 3 split in 5 files, colour plates separate). The preceding text is "Beiträge zur Araneologie (Beitr.
   Araneol.), vol. 19: Five Papers on Fossil and Extant Spiders (Araneida) ... WUNDERLICH, J. (ed.) (2026)". Newest
   = the max N.
2. No per-article entries. The volume PDF (100+ pages) holds several papers.
3. None.
4. Plain GET works. **Mixed encoding**: declared UTF-8, but one Latin-1 byte (the meta description, "J\xF6rg"), so
   decode leniently and count replacement characters.
5. **Change detection**: Apache `Last-Modified` (15 Sep 2026) and ETag, so a conditional GET suffices.
6. **Breakage**: no `Band_` link. The max N goes down. The file name pattern changes.
7. robots.txt `Disallow:` (allow all). © Jörg Wunderlich, no licence, print also sold. About one volume a year.
8. **Pattern**: whole-issue (volume) PDF only.

---

# Synthesis

## Recurring patterns (one primary pattern per site, 20 in total)

| Pattern | Sites | n |
|---|---|---|
| **A. Listing → issue page with one entry per article** (child selectors, sometimes a regex split of one heading; variant A′ listing → detail page) | AMM, Koleopt. Rundschau, Taiwania (+RIS), Entomotaxonomia (+citation_* pages), Studies & Reports, Avonia (dt/dd), HKEB (link text), Palaeontos (A′, one work per volume) | 8 |
| **B. One cumulative page holding every article** (diff by key) | Bishop Museum OP (text segments), Belgian J. Entomol. (per-year page, h3 pairs), Die Orchidee (table), Xenophora Taxonomy (citation list) | 4 |
| **C. Whole-issue PDF only** (listing of issue PDFs, no article metadata in HTML) | Int. Rock Gardener, Beitr. Araneol., Sandakania (Google Drive), Beetles World (summaries in HTML, no authors) | 4 |
| **D. Google Sites with Drive embeds** | Boletín Nakari | 1 |
| **E. Refuses automated clients** (do not crawl) | Australasian J. Herpetology (406), Folia Conchyliologica (403), Zoological Systematics (403, Magtech) | 3 |

Cross-cutting traits:
- **WordPress REST** works as a change signal or entry point on 3 sites: Orchidee (media), Beetles World (pages
  `parent=`), Sandakania (page `modified_gmt`).
- **Chinese platforms**: Entomotaxonomia (HEP, readable) and Zoological Systematics (Magtech, refused).
- **Structured per-article metadata** exists on only 2 sites: Taiwania's RIS export and Entomotaxonomia's citation_*
  meta plus JSON-LD.
- **Text only from abstracts in the HTML**: AMM, KR, Taiwania, Entomotaxonomia, Palaeontos. **Title-only at best**:
  Avonia, Xenophora, Orchidee (title plus PDF), BJE, HKEB, Studies & Reports, Bishop Museum (the rest from the PDF).
- **A regex is needed for the fields** on 8 sites: KR, BJE, Bishop, Xenophora, Palaeontos, Studies & Reports, Beetles
  World, HKEB. Fields often share one text node ("AUTHORS: title, pp. x−y").

## What a declarative adapter spec must express

A sketch (YAML, one file per journal, versioned with the adapter):

```yaml
id: kr-coleoptera
source: {issn: [0075-6547, 2960-4591]}
fetch: {encoding: utf-8|auto|force:utf-8, rate: 1/5s, conditional: true}   # ETag/Last-Modified when the site has them
listing:                         # step 1: find issues
  url: https://kr.coleoptera.at/volumes
  kind: html | wp-rest | json-in-script | dir-listing | probe   # probe: avonia{n+1}.html until 404
  item: 'a[href^="https://kr.coleoptera.at/volumes/"]'
  key: {from: href, regex: '/volumes/(\d+)$'}
  label: {css: 'img@src', regex: 'KOR_(\d+)_Cover'}
  order: key-desc                # newest = max key | first | last (Bishop: newest at the bottom)
  revisit: latest:2              # re-read the newest N issues (KR, Taiwania, Bishop grow during the year)
issue:                           # step 2: entries on the issue page
  entry: 'ul > li > article'
  # or group: {start: 'h3:-soup-contains("BJE")', until: next-start}   (sibling grouping: Taiwania, BJE, Avonia dt/dd)
  # or segments: {within: 'p', split: '<br>', anchor: 'a[href^="pdf/op"]'}   (Bishop)
  skip: {text: '^Front matter$'}
  fields:
    heading: {css: 'div.font-bold', text: plain}
    authors: {from: heading, regex: '^(?P<v>[^:]+?):', split: ', | & | and '}
    title:   {from: heading, regex: ':\s*(?P<v>.+?),\s*pp?\.', markup: keep-italics}
    pages:   {from: heading, regex: 'pp?\.\s*(?P<v>\d+\s*[−–-]\s*\d+)'}
    abstract: {css: 'div.trix-content', markup: keep-italics, optional: true}
    pdf:     {css: 'a[href*="/active_storage/"]@href', absolute: true}
    date:    {from: issue, css: 'h1', parse: {formats: ['d MMMM yyyy', 'yyyy  MMMM dd', 'yyyy'], locale: [en, de, es, zh]}}
  key: pdf                       # work identity: DOI > article URL > PDF URL > (vol, first page, first author)
article:                         # step 3, optional: follow a link per entry
  follow: 'a[href^="/abstract/"]@href'
  extract: citation-meta | json-ld | ris | fields
expect:                          # breakage checks, see below
  entries_per_issue: {min: 3}
  fill: {title: 1.0, authors: 0.9, pdf: 0.9}
  regex_hit_rate: 0.95
  listing_count: non-decreasing
  cadence: P12M                  # alert when no new issue within cadence × 1.5
  key_format: {pdf: '^https://kr\.coleoptera\.at/rails/.*\.pdf'}
licence: {code: null, open: false}   # closed: spool + purge
tdm: {check: [robots, meta:tdm-reservation, header:tdm-reservation, /.well-known/tdmrep.json]}
```

Required primitives, from the 17 readable sites:
- **Fields**: title, authors (split on `,`, `&`, `and`, `y`, `und`; caps and initials kept verbatim), pages, abstract,
  PDF URL, DOI, article URL, issue label (vol, no, year), date, language, extra identifiers (DNB, product id).
- **Selectors**: CSS with `:has()`, child combinators (HEP's unclosed `<li>`), `nth-of-type` (tables), attribute
  extraction, plus an XPath fallback for sibling axes.
- **Grouping**: element per entry (AMM, KR, HEP, Orchidee), **sibling groups** from a start marker (Taiwania, BJE,
  Avonia dt/dd, Beetles World separators), and **text segments** split at `<br>` around an anchor (Bishop, Studies &
  Reports).
- **Regex post-processing** with named groups on a field or segment, run in a fixed order, with a hit rate measured
  per run.
- **Listing kinds**: HTML links, WordPress REST (`pages?parent=`, `media?mime_type=`), JSON embedded in a script
  (Taiwania `issues={...}`), Apache directory index, sequential-URL probe (Avonia), sitemap (none useful here).
- **Pagination**: none of the 17 paginates an issue. Only the WordPress REST lists paginate (`X-WP-TotalPages`,
  `page=`). Keep a generic `next` selector anyway.
- **Follow links**: issue → article page, or → export (RIS). Each follow is limited per run.
- **Date parsing**: formats seen are "31 December, 2025", "2025  August 06" (double space), "06 August 2025", ISO in
  RIS, "[published online 12 November 2026]", "2026-01-25" after 刊出日期, Year/Month table columns, "No.27 Dec 2025",
  month × year grid cells, and "April_2026" in file names. Several locales (en, de, es, fr, zh), with partial dates
  (year or year-month only).
- **PDF links**: relative to absolute, URL-encoding of spaces (IRG, S&R), redirects to signed storage (KR
  ActiveStorage), and recording without fetching when the licence or TDM forbids it.
- **Markup**: keep `<i>`/`<em>` in titles and abstracts (Taiwania, BJE, Bishop, Avonia, Xenophora; the finder uses
  italics as evidence) and strip everything else.
- **Encoding**: forced charset (Palaeontos lies with "utf-16"), lenient decoding (Wunderlich), BOM stripping (Bishop),
  ISO-8859-1 (HKEB directory, AJH).
- **Multilingual titles**: bilingual "English [Czech]" (AMM), Chinese with Latin names (HEP), German, Spanish upper
  case (Nakari), French. Store the title verbatim, mark the language through the existing language detector, and
  optionally split `[...]` into a parallel title.

## What needs code rather than configuration

- **PDF parsing for whole-issue PDFs** (IRG, Beiträge zur Araneologie, Sandakania, HKEB 2025-26, Beetles World): find
  article boundaries, titles and authors inside a 100+ page PDF. That is a GROBID or heuristic job per journal, not a
  selector.
- **Google Sites and Drive** (Nakari): the Drive ids are only in the JavaScript-rendered page. It needs a headless
  browser or the Drive API, and small-caps spans must be put back together. Not worth it for 3 issues a year.
- **Title/summary split in one paragraph** (Beetles World): sentence heuristics.
- **Inline JSON in a script** (Taiwania): declarative with a "regex then JSONPath" primitive, but the regex is fragile
  enough to want a unit test.
- **The per-site regex sets are configuration, but they need fixtures**: store a sample page per adapter and a golden
  extraction, and run it in CI, as the eval corpora do.
- **Identity and dedup** across layers (BLR for BJE, Airiti DOI for Taiwania, DNB id for Orchidee) belongs in the
  existing `work` identity code, not in the adapter spec.

## Change detection: what works

- **Conditional GET (ETag or Last-Modified) works** on the static sites: Bishop Museum (IIS), Palaeontos, Avonia,
  Wunderlich, HKEB (Apache). That is 5 sites, each a cheap daily check.
- **Useless headers**: Drupal (BJE: Last-Modified = now), Rails (KR: weak ETag, per-request CSRF token), TYPO3 (AMM),
  Taiwania (IIS dynamic, no validators), Google Sites (`no-store`), AssoConnect.
- **WordPress REST timestamps**: Orchidee, Beetles World, Sandakania.
- **Sitemaps**: no help (HEP's per-journal sitemap has 1 URL, the others have none).
- **Default**: a **key-set fingerprint**. Hash the extracted keys (issue URLs, PDF URLs, article ids), never the raw
  HTML (tokens, timestamps and ads change it).

## Breakage signals, by reliability

Reliable:
1. The entry selector matches 0, or fewer than the adapter's minimum, on a page that answered 200 with a plausible
   size.
2. **Required-field fill rate** below the threshold (title 100%, authors ≥ 90%, PDF/link ≥ 90%), measured per run.
3. **Regex hit rate** on new entries below 95% (KR heading, Bishop segment, Xenophora citation).
4. **Key format**: DOI, PDF or article URL no longer matching the expected pattern. Keys of already-seen works that
   change (a site rebuild) also count.
5. **Listing count goes down**. Archives only grow (Bishop 860 PDFs, IRG 204, KR 38 volumes, AMM 41 tiles).
6. HTTP-level change: status (403/406/challenge page), content type, a redirect to another host, TLS failure.
   `robots.txt` or `tdm-reservation` appearing.

Useful but noisy:
7. **Cadence**: no new issue within 1.5 × the usual interval. This catches both a broken listing selector and a
   ceased journal, so it needs a human look.
8. **Encoding anomalies**: U+FFFD or "Ã" sequences in extracted text.
9. **Structure fingerprint** of the entry container (tag and class path). It catches redesigns early but also fires
   on harmless template tweaks.

Unreliable: a raw page hash, Last-Modified on dynamic CMSs, and the page size.

## The five sites best suited for a first adapter

1. **Koleopterologische Rundschau**: one clean `article` per paper with abstract and PDF. About 25 papers a year,
   mostly new species. Needs one regex.
2. **Taiwania**: about 120 papers a year with DOIs. The RIS export gives every field, italics included. Also tests the
   inline-JSON and follow-link primitives.
3. **Acta Musei Moraviae**: a clean `li` per paper with abstracts, and an archive with stable product ids.
4. **Bishop Museum Occasional Papers**: one static page with ETag. Tests text-segment parsing and the oldest-first
   ordering. Steady nomenclatural content.
5. **Belgian Journal of Entomology**: a per-year page of sibling `h3` pairs. It is timely where BLR is months late,
   and it tests sibling grouping and cross-layer dedup with BLR.

Next candidates: Die Orchidee (table and REST), Avonia (dt/dd, title-only) and Palaeontos (detail pages).

## Sites that should not be crawled (or not yet)

- **Australasian Journal of Herpetology** (smuggled.com/herp.net): 406 from mod_security for non-browser clients.
  Needs the owner's consent or an allow-listed User-Agent.
- **Folia Conchyliologica** (cernuelle.com): 403 for non-browser clients. Ask the publisher to deposit on Zenodo
  instead.
- **Zoological Systematics** (zootax.com.cn): 403 for plain clients, and only a spoofed browser gets through. Ask them
  to fix the Magtech RSS (the MAGTECH layer then works).
- **Entomotaxonomia** (HEP): readable, but the platform signals `tdm-reservation=1` (on its error template now, on pages
  per the earlier pass) and sits behind an Alibaba WAF. Metadata only, after clearance with HEP.
- **Studies and Reports**: not refused, but its TLS chain is incomplete. Fix the trust chain (or ask CZU) before an
  adapter. Never switch verification off.
- **ZOBODAT** copies (KR and others): off limits until the agreement.
- Low value for the effort, with manual entry or a Zenodo request suggested instead: Boletín Nakari (PDFs only through
  JavaScript and Drive), Sandakania (whole-issue Drive PDFs) and Xenophora Taxonomy (citations only, PDFs for members).
