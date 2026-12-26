import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import styles from '../ui/pages.module.css';
import { usePageTitle } from '../usePageTitle';

/**
 * One harvest layer: {@code layer} is its code in {@code Layer} (store). Every layer needs an entry here and a row in
 * the README's "Protocols" section; ProtocolsDocTest checks both.
 */
interface Harvest {
  layer: string;
  name: string;
  text: ReactNode;
}

export const HARVEST: Harvest[] = [
  { layer: 'CROSSREF', name: 'Crossref', text: <>The <a href="https://www.crossref.org/documentation/retrieve-metadata/rest-api/">Crossref REST API</a> (JSON): new papers by ISSN and date, with DOIs, licences and abstracts.</> },
  { layer: 'OPENALEX', name: 'OpenAlex', text: <>The <a href="https://openalex.org">OpenAlex</a> API (JSON) for journals and papers, and the free OpenAlex snapshot for the years before.</> },
  { layer: 'EUROPEPMC', name: 'Europe PMC', text: <>The <a href="https://europepmc.org/RestfulWebService">Europe PMC REST API</a>: papers by ISSN, abstracts and open full text in JATS XML.</> },
  { layer: 'DATACITE', name: 'DataCite', text: <>The <a href="https://support.datacite.org/docs/api">DataCite REST API</a> (<a href="https://jsonapi.org">JSON:API</a>) for journals whose DOIs come from DataCite.</> },
  { layer: 'OAI', name: 'OAI-PMH', text: <><a href="https://www.openarchives.org/OAI/openarchivesprotocol.html">OAI-PMH 2.0</a>, which most <a href="https://pkp.sfu.ca/software/ojs/">Open Journal Systems</a> sites offer: Dublin Core (oai_dc) or JATS records, by set and date.</> },
  { layer: 'JSTAGE', name: 'J-STAGE', text: <>The <a href="https://www.jstage.jst.go.jp/static/pages/JstageServices/TAB3/-char/en">J-STAGE WebAPI</a> (XML) and its article pages, for Japanese journals.</> },
  { layer: 'MAGTECH', name: 'Magtech', text: <>The RSS feeds and article pages of journal sites built on <a href="https://www.magtech.com.cn">Beijing Magtech</a>, for Chinese journals.</> },
  { layer: 'BLR', name: 'Biodiversity Literature Repository', text: <>The <a href="https://developers.zenodo.org">Zenodo API</a> (JSON) for the papers <a href="https://plazi.org">Plazi</a> deposits there.</> },
  { layer: 'ZENODO', name: 'Zenodo', text: <>The <a href="https://developers.zenodo.org">Zenodo API</a> (JSON) for journals that publish on Zenodo, by community or journal title.</> },
  { layer: 'FEED', name: 'RSS and Atom feeds', text: <>RSS 0.9x, 1.0 and <a href="https://www.rssboard.org/rss-specification">2.0</a> and <a href="https://www.rfc-editor.org/rfc/rfc4287">Atom 1.0</a>, asked every three hours with conditional requests: new papers within hours.</> },
  { layer: 'HTML', name: 'Journal websites', text: 'For a journal that has none of the above, a small reader made for its website.' },
];

/** The protocols and formats Garrulus reads, how it treats the sites it reads, and what it offers. */
export function ProtocolsPage() {
  usePageTitle('Protocols');
  return (
    <div className={styles.prose}>
      <h1 className={styles.pageTitle}>Protocols</h1>
      <p className={styles.lede}>
        How Garrulus finds papers, how it treats the websites it reads, and what it offers in return.
      </p>

      <h2 id="reading">How Garrulus finds papers</h2>
      <p>Garrulus reads each journal through every channel it has. The channels fill each other's gaps:</p>
      <dl>
        {HARVEST.map((h) => (
          <div key={h.layer}>
            <dt>{h.name}</dt>
            <dd>{h.text}</dd>
          </div>
        ))}
      </dl>
      <p>
        Full text comes as <a href="https://jats.nlm.nih.gov">JATS</a> or <a href="https://tei-c.org">TEI</a> XML, or as an
        open PDF read by <a href="https://github.com/kermitt2/grobid">GROBID</a>. Open articles in PubMed Central are
        read from <a href="https://pmc.ncbi.nlm.nih.gov/tools/pmcaws/">its open data bucket on AWS</a> first and from
        Europe PMC only when the bucket lacks them; NCBI's <a href="https://pmc.ncbi.nlm.nih.gov/tools/id-converter-api/">PMC
        ID Converter</a> finds an article's PMCID when Europe PMC is unavailable. Names are found
        with <a href="https://github.com/gnames/gnfinder">gnfinder</a> and matched to
        the <a href="https://www.catalogueoflife.org">Catalogue of Life</a> through
        the <a href="https://api.checklistbank.org">ChecklistBank API</a>. The services themselves are credited on
        the <Link to="/attributions">Attributions</Link> page.
      </p>

      <h2 id="zobodat">ZOBODAT</h2>
      <p>
        <a href="https://www.zobodat.at/">ZOBODAT</a> (zobodat.at), the Zoological-Botanical Database, offers no feed or API.
        Where Garrulus reads it, it crawls the publication series, volume and article pages (HTML) and reads the article PDFs,
        by agreement with ZOBODAT: Garrulus may use and store the PDFs to find names, never passes them on, and shows only the
        names and short snippets. It makes one request per second at most, one at a time, and answers the site's Anubis bot
        challenge itself, as ZOBODAT agreed. The series form a collection of journals.
      </p>

      <h2 id="publishers">For publishers: how Garrulus reads your site</h2>
      <ul>
        <li>
          It follows your <code>robots.txt</code> (<a href="https://www.rfc-editor.org/rfc/rfc9309">RFC 9309</a>) with the agent token <code>garrulus</code>, and
          its <code>Crawl-delay</code>. Without one it waits at least 5 seconds between two requests.
        </li>
        <li>
          Every request says who it is: <code>Garrulus/&lt;version&gt; (+https://www.catalogueoflife.org)</code>.
        </li>
        <li>
          A bot challenge on your site (<a href="https://github.com/TecharoHQ/anubis">Anubis</a>) is a refusal, and Garrulus does not
          work around it. The one exception is a site whose owner has agreed in writing that Garrulus answers the
          challenge: there it computes the proof of work itself, under its own User-Agent and within the same spacing
          and one-at-a-time limits, and keeps the token only in memory.
        </li>
        <li>
          A <a href="https://contentsignals.org"><code>Content-Signal</code></a> of <code>search=no</code>, in <code>robots.txt</code> or a header, stops it
          reading your site.
        </li>
        <li>
          A text and data mining reservation under the <a href="https://www.w3.org/community/tdmrep/">TDM Reservation Protocol</a> (a <code>tdm-reservation</code> header
          or meta tag, or <code>/.well-known/tdmrep.json</code>) keeps it from downloading your PDFs. It still reads
          titles and abstracts.
        </li>
        <li>
          A major service (Crossref, Europe PMC, OpenAlex, ...) found down, after 3 failures in a row (a 502, 503 or
          504, or no connection; a 500 or a 429 is an answer), is not asked again for its hold (10 minutes by default);
          after it one request tests it.
        </li>
        <li>
          Your site is left alone when it is in trouble: after three calls in a row, over at least 5 minutes, that end
          in a 502, 503 or 504 or without an answer, Garrulus sends nothing for 30 minutes and then a single request to
          see whether the site is back.
        </li>
        <li>
          Full text is kept and shown only under an open licence. For other papers, Garrulus keeps the names it found
          and short snippets.
        </li>
        <li>
          When your articles name a journal policy page as their licence, an editor reads that page before Garrulus
          counts its licence. Garrulus reads it again once a month and compares only the policy text. If the policy
          changes or disappears, Garrulus stops keeping the full text until an editor has read the page again.
        </li>
      </ul>
      <p>
        Questions about your journal: see <Link to="/about#contact">Contact</Link>.
      </p>

      <h2 id="offering">What Garrulus offers</h2>
      <ul>
        <li>
          A JSON API under <code>/api</code>, described in <a href="/api/openapi.yaml">OpenAPI</a>. The Catalogue of
          Life website may call it from the browser.
        </li>
        <li>
          Atom feeds of new papers for every taxon, name, journal, collection of journals and taxonomic group, and a
          private feed for each thing you follow. The API lists the collections (<code>/api/collections</code>) and
          filters papers, journals and the taxon tree by one (<code>collection=&lt;slug&gt;</code>).
        </li>
        <li>Link previews (<a href="https://ogp.me">Open Graph</a>) when you share a paper, name, taxon, journal or collection.</li>
        <li>
          Sign-in with <a href="https://orcid.org">ORCID</a> or a link by email. Every alert mail can be unsubscribed with one click (<a href="https://www.rfc-editor.org/rfc/rfc8058">RFC 8058</a>).
        </li>
      </ul>
    </div>
  );
}
