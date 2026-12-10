import { JSTAGE_HOME } from '../components/WorkSources';
import styles from '../ui/pages.module.css';
import { usePageTitle } from '../usePageTitle';

const JSTAGE_TERMS = 'https://www.jstage.jst.go.jp/static/pages/WebAPI/-char/ja';

/** The services Garrulus takes its data from, each with the credit it asks for. */
export function AttributionsPage() {
  usePageTitle('Attributions');
  return (
    <div className={styles.prose}>
      <h1 className={styles.pageTitle}>Attributions</h1>
      <p className={styles.lede}>
        Garrulus is built on the open data of many services. Every paper links to its journal and to the records it came
        from, under "Sources" on its page.
      </p>

      <h2 id="jstage">J-STAGE</h2>
      <p>
        Some papers, with their abstracts and dates, come from J-STAGE, the journal platform of the Japan Science and
        Technology Agency (JST). Information from J-STAGE is provided by JST and subject to the{' '}
        <a href={JSTAGE_TERMS}>J-STAGE WebAPI terms of use</a>.
      </p>
      <p><a href={JSTAGE_HOME}>Powered by J-STAGE</a></p>

      <h2>Other sources</h2>
      <ul>
        <li><a href="https://www.catalogueoflife.org">Catalogue of Life</a>: the names and classification every name is matched to.</li>
        <li><a href="https://openalex.org">OpenAlex</a>: journals and papers (CC0).</li>
        <li><a href="https://www.crossref.org">Crossref</a>: papers and their DOIs.</li>
        <li><a href="https://europepmc.org">Europe PMC</a> and <a href="https://pmc.ncbi.nlm.nih.gov">PubMed Central</a>: abstracts and open full text.</li>
        <li><a href="https://zenodo.org/communities/biosyslit">Biodiversity Literature Repository</a> and <a href="https://plazi.org">Plazi</a>: papers and treatments.</li>
        <li><a href="https://doaj.org">DOAJ</a>: open-access journals.</li>
        <li><a href="https://doi.org/10.7910/DVN/OCZNVY">PKP Beacon</a>: journals running Open Journal Systems (CC0).</li>
        <li><a href="https://www.issn.org">ISSN International Centre</a>: the ISSN-L table that links a journal's ISSNs.</li>
        <li><a href="https://www.geonames.org">GeoNames</a>: place names that help tell a place from a scientific name (CC BY 4.0).</li>
        <li><a href="https://github.com/gnames/gnfinder">gnfinder</a> of Global Names: finding names in text.</li>
        <li>The journals' own websites, archives (OAI-PMH) and feeds.</li>
      </ul>
    </div>
  );
}
