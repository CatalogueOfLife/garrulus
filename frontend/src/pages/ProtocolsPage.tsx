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
  text: string;
}

export const HARVEST: Harvest[] = [
  { layer: 'CROSSREF', name: 'Crossref', text: 'The Crossref REST API (JSON): new papers by ISSN and date, with DOIs, licences and abstracts.' },
  { layer: 'OPENALEX', name: 'OpenAlex', text: 'The OpenAlex API (JSON) for journals and papers, and the free OpenAlex snapshot for the years before.' },
  { layer: 'EUROPEPMC', name: 'Europe PMC', text: 'The Europe PMC REST API: papers by ISSN, abstracts and open full text in JATS XML.' },
  { layer: 'DATACITE', name: 'DataCite', text: 'The DataCite REST API (JSON:API) for journals whose DOIs come from DataCite.' },
  { layer: 'OAI', name: 'OAI-PMH', text: 'OAI-PMH 2.0, which most Open Journal Systems sites offer: Dublin Core (oai_dc) or JATS records, by set and date.' },
  { layer: 'JSTAGE', name: 'J-STAGE', text: 'The J-STAGE WebAPI (XML) and its article pages, for Japanese journals.' },
  { layer: 'MAGTECH', name: 'Magtech', text: 'The RSS feeds and article pages of journal sites built on Beijing Magtech, for Chinese journals.' },
  { layer: 'BLR', name: 'Biodiversity Literature Repository', text: 'The Zenodo API (JSON) for the papers Plazi deposits there.' },
  { layer: 'ZENODO', name: 'Zenodo', text: 'The Zenodo API (JSON) for journals that publish on Zenodo, by community or journal title.' },
  { layer: 'FEED', name: 'RSS and Atom feeds', text: 'RSS 0.9x, 1.0 and 2.0 and Atom 1.0, asked every three hours with conditional requests: new papers within hours.' },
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
        Full text comes as JATS or TEI XML, or as an open PDF read by GROBID. Names are found with gnfinder and matched to
        the Catalogue of Life through the ChecklistBank API. The services themselves are credited on
        the <Link to="/attributions">Attributions</Link> page.
      </p>

      <h2 id="publishers">For publishers: how Garrulus reads your site</h2>
      <ul>
        <li>
          It follows your <code>robots.txt</code> (RFC 9309) with the agent token <code>garrulus</code>, and
          its <code>Crawl-delay</code>. Without one it waits at least 5 seconds between two requests.
        </li>
        <li>
          Every request says who it is: <code>Garrulus/&lt;version&gt; (+https://www.catalogueoflife.org)</code>.
        </li>
        <li>
          A <code>Content-Signal</code> of <code>search=no</code>, in <code>robots.txt</code> or a header, stops it
          reading your site.
        </li>
        <li>
          A text and data mining reservation under the TDM Reservation Protocol (a <code>tdm-reservation</code> header
          or meta tag, or <code>/.well-known/tdmrep.json</code>) keeps it from downloading your PDFs. It still reads
          titles and abstracts.
        </li>
        <li>
          Full text is kept and shown only under an open licence. For other papers, Garrulus keeps the names it found
          and short snippets.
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
          Atom feeds of new papers for every taxon, name, journal and taxonomic group, and a private feed for each
          thing you follow.
        </li>
        <li>Link previews (Open Graph) when you share a paper, name, taxon or journal.</li>
        <li>
          Sign-in with ORCID or a link by email. Every alert mail can be unsubscribed with one click (RFC 8058).
        </li>
      </ul>
    </div>
  );
}
