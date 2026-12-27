# Design switch: Archive (B) and Review (C) — design

> Since 2026-12-27 Newspaper (here "Review") is the only design: Archive (B), the switch and `?design=` were removed.

Date: 2026-12-05. Status: approved by Markus. Branch `review-design`.

## Context

On 2026-11-17 Markus chose direction B ("Archive") of three mockups. The mockups are in
`.superpowers/brainstorm/2026-11-17-frontend-redesign/content/directions.html`, with a screenshot in `Garrulus C.png`.
He also finds C ("Review") interesting: heavy condensed headlines over a serif text face, a newspaper masthead, and a
three-column front page. He wants every visitor to be able to switch between the two designs, remembered in the browser.

Decided with Markus (2026-12-05):
- **Who switches:** every visitor. Both designs are a permanent part of the product, light and dark.
- **Reach of C:** the full design. C's type on every page, the C masthead on every page, and the newspaper front page.
- **Front page:** the newspaper grid, then a list:
  - The grid shows when the search has no query and no filter except a taxgroup chip or "New names only".
  - It has a lead row of 3 works, then the other 17 as smaller headlines in 3 columns.
  - Chips replace the sidebar, and "All filters" opens the full sidebar.
  - A typed query or any other filter switches to today's list with the sidebar, set in C's type.
- **The switch:** in the footer of every page. It reads "Design: Archive · Review", with the current design underlined in red.

My calls (Markus can correct):
- B stays the default. The choice is kept in localStorage under `garrulus-design`. There is no account field and no
  backend change.
- **The C masthead keeps the jay mark in front of "Garrulus"** (Markus, 2026-12-05), on the front page and in the
  compact masthead. The mark stands as tall as the wordmark's capital G, with the bottoms aligned on the baseline and
  a gap of about a fifth of the mark's height. That is roughly 110 px beside the 150 px display wordmark and 40 px beside
  the 56 px compact one; set the exact size by eye against Archivo's cap height. It shrinks with the display size at
  the breakpoints.
- The colours are unchanged: the same five tokens, the same red rule, the same dark scheme. Only type and layout differ,
  so `contrast.test.ts` stays valid as it is.
- C's fonts come from the mockup: **Archivo** (variable `wdth` 62–125 and `wght`, upright and italic) and
  **Source Serif 4** (variable, upright and italic). Both are self-hosted through `@fontsource-variable/*` and make no
  third-party request. Browsers fetch a font file only when a face is used, so B visitors download nothing extra.

## Approach (chosen: a token skin plus a few C components)

1. **Recommended: a token skin with a few C components.** A `data-gr-design="review"` attribute on `<html>` overrides
   the font and type tokens in `tokens.css`, the same mechanism dark mode uses. A few components render a C variant:
   the masthead, the front-page grid, the chips and the compact masthead. Pages keep a single implementation.
2. *Rejected:* a second Mantine theme swapped in `MantineProvider`. Most of the styling lives in CSS modules on
   `--gr-*` tokens, not in the theme, so it would still need approach 1 and adds a re-render of the whole tree.
3. *Rejected:* separate page components per design. That duplicates every page and lets the two designs drift apart.

## Implementation

### 1. Design state and the pre-paint script
- `frontend/src/design.ts` (new): `type Design = 'archive' | 'review'` and `useDesign()`, which returns
  `[design, setDesign]`. It reads and writes localStorage `garrulus-design`, sets
  `document.documentElement.dataset.grDesign`, and notifies other tabs through the `storage` event. It is a small
  external store (`useSyncExternalStore`), so the footer and the pages update together.
- `frontend/index.html`: next to Mantine's colour-scheme script, an inline script sets `data-gr-design` before the
  bundle runs, so C does not flash in as B. `indexHtml.test.ts` already checks this file: extend it.

### 2. Tokens and fonts
- `package.json`: add `@fontsource-variable/archivo` and `@fontsource-variable/source-serif-4`. Check which CSS entry
  carries the `wdth` axis, probably `wdth.css` and `wdth-italic.css`.
- `styles/tokens.css`: new tokens, with B's values equal to today's look:
  - `--gr-font-text`: body and running text.
  - `--gr-font-head`: titles and headings, with `--gr-head-stretch` and the existing `-weight` tokens.
  - `--gr-font-ui`: nav, buttons, meta and chips, with `--gr-ui-stretch` and `--gr-ui-weight`.
  - Add the missing `-weight` and `-tracking` tokens for `head` and `item`.
  - `[data-gr-design='review']` overrides them from the mockup: text Source Serif 4; head Archivo at 70% stretch,
    weight 750 (page title 44 px at line 1.02, item titles 22 px); UI Archivo at 85%, weight 500, and 600 for the
    journal line; display Archivo at 62%, weight 850, 150 px, line 0.8 (96 and 64 px at the breakpoints).
- `styles/global.css`: import the two fonts. Let `body` use `--gr-font-text` and form controls `--gr-font-ui`. The rule
  "bold is 500" becomes a token: Archivo has real heavy weights.
- `theme.ts`: `fontFamily` and `headings.fontFamily` read the tokens, `var(--gr-font-ui)` and `var(--gr-font-head)`,
  instead of the hard-coded stack.
- Apply the head and UI tokens where the type tokens are used today: `ui/title.module.css`, `list.module.css`,
  `headRow.module.css`, `pages.module.css`, `work.module.css`, `emptyState.module.css`, `theme.module.css` (buttons,
  pills, inputs, menus) and `pages/admin/admin.module.css`. In C, authors and the meta line use the serif in italic,
  as in the mockup, and the act markers use the UI face at 600.

### 3. The masthead (C header)
- `ui/PageHeader.tsx`: in C both variants render the masthead (CSS in a new `ui/masthead.module.css`).
  - **big** (search page): the mark and the display wordmark on the left, the tagline on the right in serif 21 px, then a 4 px ink
    rule. Below it a bar with the site links, the account and, on the right in red, today's date (`en-GB`, e.g.
    "Saturday 5 December 2026") and the total number of works. Then a 1 px rule.
  - **compact** (every other page): the mark and the same wordmark at about 56 px and the same bar, without the date and count. This
    avoids a works query on every page.
  - The tagline reads "Names in the literature of biodiversity science, read every day from N journals". Below
    1024 px it goes under the wordmark.
- `SiteMenu` and `AccountMenu` in C: plain text links. The current page is red, as in the mockup and the red rule. The
  account is a text link ("Sign in", or the name as the menu trigger), not a pill. The burger menu stays below `sm`.

### 4. The front page (search page in C)
- `pages/SearchPage.tsx`: `const frontPage = design === 'review' && isFrontPageFilter(filter)`. The filter qualifies
  when it has no `q` and only `taxgroup`, `hasActs` and `offset` are set. With `frontPage`, render `<FrontPage>`;
  otherwise the existing list with its sidebar.
- `components/FrontPage.tsx` (new), with `frontPage.module.css`:
  - **Chip row:** one square outline chip per top-level taxgroup, with its count from `facets.taxgroup` (parent order
    from `getTaxGroups`, as `FilterSidebar` does). The chosen chip is filled with ink, as in the mockup. Then "New
    names only" (`hasActs=true`) and "All filters", which opens the full `FilterSidebar` in a `Collapse` under the
    chips. Picking another filter there leaves the front page and shows the list. The search field sits at the right
    end of the row and wraps below it on narrow screens.
  - **Grid:** the first 3 works form the lead row (`1.35fr 1fr 1fr`, ink rules between the columns, the first title at
    42 px and the others at 32 px). The remaining 17 follow in 3 equal columns with smaller titles (22 px), under an ink
    rule. Each page has the same layout. Below 1024 px there are 2 columns, below 768 px 1 column.
  - Pagination, the skip link, the count `HeadRow` and the taxgroup `FollowActions` stay as on the list page.
- `ui/WorkItem.tsx`: a `variant` prop: `'list'` (today), `'lead'` and `'column'`. The column variants put the journal
  line in red UI type first (journal, volume, date), then the title, the authors in serif italic, the main names with
  act markers under a soft rule, and the text level in grey. It reuses `SciTitle`, `SciName`, `MetaLine` (or its parts)
  and `LicenceMark`. The italics rule and the act markers are unchanged.

### 5. The switch
- `ui/Footer.tsx`: "Design: Archive · Review" as two buttons styled as links (`aria-pressed` on the current one,
  underlined in red). They call `setDesign`.
- `pages/DesignPage.tsx` (`/design`): the same switch at the top, so the specimen page shows each design's tokens and
  components in both schemes.

### 6. Docs
- `docs/archive/specs/2026-12-05-review-design-switch-design.md`: this design (context, decisions, approaches,
  my calls), committed first.
- `docs/brand/README.md`: a section "Design C (Review)". It covers the second skin: its typefaces, the type table of the
  overrides, the masthead with the mark and its sizes, and the colours shared with B. Also note that B's "one grotesk" rule
  applies to Archive only.
- `CLAUDE.md`: one line under "Brand": two designs, the switch, the tokens.

## Verification
- `cd frontend && npm test`: new tests:
  - `design.test.ts`: default `archive`, persistence, the attribute is set, the `storage` sync.
  - `Footer.test.tsx`: the switch toggles and marks the current design.
  - `SearchPage.test.tsx`: in C, front-page filters render the grid (3 lead and 17 column items, the chips with counts,
    "All filters" opens the sidebar); a `q` or a `code` filter renders the list. In B nothing changes.
  - `PageHeader.test.tsx`: the masthead in C, with the date and works count on the big variant only.
  - `indexHtml.test.ts`: the pre-paint script.
  - `contrast.test.ts` unchanged and passing.
- `npm run build`: the type check and the bundle, including the font files.
- Visual check with Playwright against a local stack (Vite on 5173 against a `web` with data, or the scratch config
  `vite.devrun.config.ts`):
  - Screenshots of `/`, a filtered search, `/work/<id>`, `/taxon/<id>`, `/source/<id>` and `/design`, each in Archive
    and Review, light and dark, at 1280, 900 and 390 px wide.
  - Compare the C front page with `Garrulus C.png`.
  - Reload in C and confirm there is no flash of B.

## Changes made while building (2026-12-05)

- **Chips:** only the mockup's five groups (Animals, Insects, Plants, Fungi, Prokaryotes). With nine, the chips wrapped
  and pushed the search field onto a line of its own. Their counts come from a request without the taxgroup filter, so
  every chip keeps its count while one is chosen.
- **Count row:** on the front page it shows only once a chip filters, because the bar already shows the total.
- **Columns:** at most five main names per work, then "and N more".
- **Components:** the column item is its own component (`ui/FrontItem.tsx`), not a `variant` of `WorkItem`.
- **Page title:** 44 px, not 40: the condensed face reads smaller.
- **Masthead count:** the number of works comes from an unfiltered `limit=1` request (`works-total`).
- **Name (2026-12-05, Markus):** the design is called **Newspaper**, not Review, in the UI and in the code (value
  `newspaper`, `data-gr-design="newspaper"`); this spec keeps its file name.
