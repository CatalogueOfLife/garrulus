# Garrulus brand

**Garrulus** is the public name of the application: the genus of the European jay, *Garrulus glandarius*. Jays are
loud, curious birds that notice everything in the wood and spread what they find, which is what the application does
with names in the literature. Code, configuration, deployment and the GitHub repository say `garrulus` too (the working title was
`nametracker`).

**Use "Garrulus" for everything people see:** UI and page titles, logo, favicon, email sender name, feed titles,
OpenAPI title, public URLs and the outgoing HTTP User-Agent (`Garrulus/<version> (+https://www.catalogueoflife.org)`).

The identity is black and white with one red: one grotesk for everything, black rules, outline pills, and red only
where something needs attention. The values below come from `frontend/src/styles/tokens.css`; that file is the source
when the two disagree.

## The mark

A jay's head in one colour: a solid head with a swept-back crest, a pale eye cut out, two cuts that start in the crest
notches and run the crest feathers on into the head, and a third cut that draws the black moustache stripe running on
from the bill. Black on white, white on black; never in red or grey, never outlined, never on a colour.

| File | Use |
|---|---|
| `garrulus-mark.svg` | The mark in `currentColor`, for inline use. As an image it renders black. |
| `garrulus-mark-black.svg` | Black, for white or light backgrounds. |
| `garrulus-mark-white.svg` | White, for black or dark backgrounds. |
| `garrulus-lockup.svg` | Mark and wordmark, both as outlines (no font needed), in `currentColor`, for use outside the app: other sites, slides, print. |
| `frontend/public/favicon.svg` | Black mark that turns white when the browser is in dark mode (`prefers-color-scheme` inside the SVG); cropped closer to the mark. |
| `frontend/public/og-image.png` | The link preview of every page (1200×630, Open Graph and X/Twitter tags in `frontend/index.html`): the lockup in black, centred on white. |
| `frontend/public/apple-touch-icon.png`, `icon-512.png` | The black mark on white as PNG (180 and 512 px) for home screens and previews that take no SVG. |
| `frontend/src/ui/Mark.tsx` | The mark in the app: `<Mark size={38} title="Garrulus" />` in `currentColor`; without a `title` it is hidden from screen readers. |

**Geometry:** a 100-unit square (`viewBox="0 0 100 100"`). The head is one outline from the bill tip at (97, 52); the
crest notches are at (28, 30) and (30, 45), and each crest cut starts exactly in its notch; the eye is a circle at
(61, 41), radius 4.6; all three cuts taper to points inside the head. The files and `Mark.tsx` are one path filled
even-odd (head, eye, cuts), with no masks and no ids. A change to the geometry goes into all of them at once.

## Lockups and sizes

The wordmark is "Garrulus" in Schibsted Grotesk 500, upright (here it is the application's name, not the genus), with
the mark to its left.

- **Compact** (the header of every page but search): mark 38 px beside a 30 px wordmark, so the mark is 1.27 times
  the type size. `garrulus-lockup.svg` is this lockup as approved in the mockup: a third of the type size between
  them, centred on each other, letter-spacing −0.03em.
- **Big** (the search page): mark 96 px beside the display wordmark (`--gr-type-display`: 132 px, 88 px below 768 px,
  56 px below 480 px; letter-spacing −0.045em), bottoms aligned. Above it, the tagline on the left and the site menu
  and account on the right, at the same place as in the compact header but with no rule under them. Below it, a rule,
  then the intro text ("Garrulus reads … journals …") left of the search field, with no rule under that row.
- **Large mark alone:** empty states and error pages use the mark at 120 px instead of an illustration.
- **Small sizes:** the crest cuts, the eye and the moustache read from 32 px up. At 16 px the cuts blur and the
  moustache disappears; what remains is the silhouette with the eye, which is what the favicon shows.

## Colour

| Token | Light | Dark | Role |
|---|---|---|---|
| `--gr-paper` | `#FFFFFF` | `#000000` | Page background |
| `--gr-ink` | `#000000` | `#FFFFFF` | Text, rules, the logo, outlines; the fill of the one primary button |
| `--gr-grey` | `#6E6E6E` | `#9A9A9A` | Secondary text: meta lines, counts, hints |
| `--gr-rule-soft` | `#D6D6D6` | `#3A3A3A` | The rare minor separator inside dense blocks (tables); never between list items, never text |
| `--gr-red` | `#D2381C` | `#E8553A` | Attention, see below |

The dark scheme is the light one inverted: black paper, white ink.

**Contrast on paper (WCAG 2.1, computed as in `frontend/src/styles/contrast.test.ts`, which requires 4.5:1 for every
text colour):**

| Pair | Light | Dark |
|---|---|---|
| `--gr-ink` on `--gr-paper` | 21.00 | 21.00 |
| `--gr-grey` on `--gr-paper` | 5.10 | 7.46 |
| `--gr-red` on `--gr-paper` | 4.86 | 5.79 |
| `--gr-rule-soft` on `--gr-paper` (not for text) | 1.45 | 1.85 |

**Red means "look here", and only that:** new names (the act markers "sp. nov.", "comb. nov." and the others), the
current place (the active nav item, a chosen filter, the current page in pagination), errors, and the keyboard focus
ring (2 px, offset 2 px). Red is never a fill behind text and never decoration. Success messages are plain ink.

**No blue, no fawn.** The first identity's jay plumage palette (jay blue, fawn) and the feather mark are gone, and so
is any other colour: no green for success, no amber for warnings, no tints. Links are ink, underlined on hover and in
running text; the current place is underlined in red.

## Type

**Schibsted Grotesk**, weights 400 and 500, upright and italic, Latin and Latin Extended (for authors such as Pražák and
diacritics in names), self-hosted through `@fontsource/schibsted-grotesk`: no request to a third party. The fallback
stack is `'Helvetica Neue', Arial, sans-serif` (also the stack of the digest mail, since mail clients load no web
fonts). Figures are proportional; counts are right-aligned instead of tabular. Sentence case throughout: no all-caps
labels and no letter-spaced capitals.

| Token | Size (px) | Line height | Weight | Letter-spacing | Use |
|---|---|---|---|---|---|
| `--gr-type-display` | 132 (88 below 768 px, 56 below 480 px) | 0.9 | 500 | −0.045em | The big wordmark on the search page |
| `--gr-type-title` | 40 | 1.1 | 500 | −0.02em | Page title (taxon, name, work, journal) |
| `--gr-type-lede` | 22 | 1.3 | 400 | −0.01em | Intro text in the side column, the abstract's first lines |
| `--gr-type-head` | 22 | 1.25 | 500 | −0.01em | Section headings |
| `--gr-type-item` | 18 | 1.3 | 500 | −0.005em | Work titles in lists (search results, a taxon's papers) |
| `--gr-type-body` | 16 | 1.5 | 400 | | Running text, article full text |
| `--gr-type-ui` | 15 | 1.4 | 400 | | Nav, filters, names lists, buttons |
| `--gr-type-meta` | 14 | 1.4 | 400 | | Authors, journal, date, text level (grey); the main names under a listed work (ink) |
| `--gr-type-small` | 13 | 1.4 | 400 or 500 | | Facet group headings, footnotes, the header's top line |

Each token is a `-size` and a `-line` variable in `tokens.css`.

## Scientific names: the italics rule

Genus and below are set in italic; family and above in roman; authorship and qualifiers ("sp. nov.", "cf.",
"Bleeker, 1860") in roman. When a name's rank is unknown, the style is decided in this order:

1. The name's own rank.
2. The Catalogue of Life usage rank where the name is placed.
3. The name's shape: binomials and trinomials are italic; any uninomial is roman, because roman makes no claim.
4. OTU codes (BOLD BINs, UNITE SHs) are always roman.

Act markers follow the name in red, roman, at the same size. A family name in italic or a genus in roman is a bug.
The digest mail and the Hits page have no ranks and go by the shape (step 3).

## Page layout

- Under the header, the first row holds the page's own head: its title and sub-line, or on the search page the
  result count.
- Below that row, the two columns both start with a rule at the same height. Nothing stands above the first rule of
  either column.
- The page actions (the Atom feed as a round outline button with the feed glyph, then the Follow pill) sit in that first row, flush right over the side column, under
  the header's account menu. Every page that can be followed puts them there (`ui/HeadRow.tsx`,
  `components/FollowActions.tsx`). Below 1024 px they follow the title.

## Design C (Newspaper)

Visitors choose between two designs in the footer of every page ("Design: Archive · Newspaper"). The choice is kept in
the browser (localStorage `garrulus-design`, `archive` or `newspaper`; none is Newspaper). Newspaper is the default
since 2026-12-11 (before, Archive was, and was saved as no value, so those visitors now see Newspaper); Archive is
everything above. Newspaper is direction C of the 2026-11-17 mockups, called Review there
(`docs/superpowers/specs/2026-12-05-review-design-switch-design.md`): heavy condensed headlines over a serif text face, a
masthead, and a front page in newspaper columns.

**What stays:** the colours, the dark scheme, the red rule, the mark, the italics rule and sentence case. Newspaper
changes type and layout only. The "one grotesk for everything" rule above is Archive's.

**Typefaces**, self-hosted like Schibsted Grotesk (`@fontsource-variable/*`, OFL): **Archivo** (variable width 62–125 %,
weights 100–900, upright and italic) for headlines and the interface, and **Source Serif 4** (variable, upright and
italic) for text. A browser downloads them only when Newspaper is on.

| Role | Face | Use |
|---|---|---|
| Masthead wordmark | Archivo 62 %, 850, 150 px (96 below 768 px, 64 below 480 px), line 0.8 | "Garrulus" on the front page; 56 px (44 px on phones) on every other page |
| Headlines | Archivo 70 %, 750 | Page titles 44 px; the front page's lead story 42 px, its two neighbours 32 px, the columns and list items 22 px, briefs 19 px; section headings 26 px |
| Interface | Archivo 85 %, 500 (600 for the journal line and act markers) | Nav bar, buttons, chips, facets, meta lines, counts |
| Text | Source Serif 4, 400 | Body 17 px, lede and tagline 21 px; authors in italic on the front page; names lists |

**The masthead:** the mark in front of the wordmark, as tall as its capital G with its foot on the baseline, and on the
front page the tagline right ("Names in the literature of biodiversity science, read every day from N journals"). Under
them a 4 px ink rule (3 px on the compact masthead), then the bar: the site links (the current one in red), the account
as a plain link, and on the front page the date ("Saturday 5 December 2026") and the number of works in red, then a 1 px rule.

**The journal line:** wherever a work is shown outside the admin pages (front page, work lists, the work page), its
journal, volume, issue, pages and date stand in red interface type (600) above the headline, e.g. "ZooKeys 1297(3):
311–337, 16 Nov 2026"; the grey meta line under the headline keeps the authors, the text level and the licence. A
publication date in running text (a name's first appearance) is red too. Archive keeps them in the grey meta line.

**The front page:** while the search has no query and no filter but a chip's, the first page of works (20) is set as a
newspaper page; older works continue as the list ("Older works →", the second page). By news value: works with new
names take the six big slots first, then the newest others; the big slots and the briefs each keep the date order.
- A lead row of three (1.35 : 1 : 1, ink rules between): the lead story 42 px, its neighbours 32 px.
- Under an ink rule, a band of two thirds and one third: the feature (32 px, its names in two columns) with two
  stories beside each other under it, and the "In brief" column of five briefs.
- The other nine briefs in three columns under an ink rule.
- Each story: the journal line in red, the headline, the authors in italic, at most five lines of main names under a
  soft rule (names with acts and their markers, then bi- and trinomials, each alphabetical and one a line, then the
  uninomials from the most specific rank up (genus before family) on one line, separated by commas; a genus a listed
  name already carries is left out; the work lists order them the same way, the uninomials on one line in Newspaper
  only), the text level in grey. Each brief: the icons of its most specific taxonomic groups (at most two) in a narrow
  column, the journal and date in red, the headline at 19 px.
- Below 1024 px the band stacks and "In brief" runs in two columns; below 768 px everything is one column.

Above it, square chips (Animals, Insects, Plants, Fungi, Prokaryotes with their counts, "New names only", "All
filters"); the chosen chip is filled with ink. Any other filter, a query or a later page shows the list with its
sidebar, in Newspaper's type.

**In code:** `frontend/src/design.ts` (the choice, `useDesign()`), the `data-gr-design="newspaper"` attribute on `<html>`
(set before the bundle by `index.html`), the role tokens `--gr-font-text`, `--gr-font-head`, `--gr-font-ui` with their
stretch and weight tokens and the Newspaper block in `tokens.css`, `ui/Masthead.tsx`, `components/FrontPage.tsx`,
`ui/FrontItem.tsx` and `ui/JournalLine.tsx`. A new style rule takes its face from a role token, never from a font name.

## In code

- `frontend/src/styles/tokens.css`: every colour, type, space and layout token; dark values under
  `[data-mantine-color-scheme='dark']`.
- `frontend/src/styles/global.css`: the font imports, body text, links and the red focus ring.
- `frontend/src/theme.ts`: the Mantine theme on the tokens (pills for buttons and inputs, square corners elsewhere,
  no shadows).
- `frontend/src/ui/Mark.tsx`: the mark.
