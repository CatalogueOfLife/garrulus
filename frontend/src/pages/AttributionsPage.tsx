import type { ReactNode } from 'react';
import styles from '../ui/pages.module.css';
import { usePageTitle } from '../usePageTitle';

const JSTAGE_TERMS = 'https://www.jstage.jst.go.jp/static/pages/WebAPI/-char/ja';

interface Source {
  id: string;
  name: string;
  text: ReactNode;
}

/** The services Garrulus takes its data from, each with the credit it asks for; shown in alphabetical order. */
export const SOURCES: Source[] = [
  {
    id: 'blr',
    name: 'Biodiversity Literature Repository and Plazi',
    text: <>Papers and treatments that <a href="https://plazi.org">Plazi</a> deposits in
      the <a href="https://zenodo.org/communities/biosyslit">Biodiversity Literature Repository</a> on Zenodo.</>,
  },
  {
    id: 'col',
    name: 'Catalogue of Life',
    text: <>The names and classification every name is matched to come from
      the <a href="https://www.catalogueoflife.org">Catalogue of Life</a>.</>,
  },
  {
    id: 'crossref',
    name: 'Crossref',
    text: <>Papers, their DOIs, licences and many abstracts come from <a href="https://www.crossref.org">Crossref</a>.</>,
  },
  {
    id: 'doaj',
    name: 'DOAJ',
    text: <>The <a href="https://doaj.org">Directory of Open Access Journals</a> helps find and describe open-access journals.</>,
  },
  {
    id: 'europepmc',
    name: 'Europe PMC and PubMed Central',
    text: <>Abstracts and open full text come from <a href="https://europepmc.org">Europe PMC</a> and
      from <a href="https://pmc.ncbi.nlm.nih.gov">PubMed Central</a>, whose ID Converter also gives article
      identifiers.</>,
  },
  {
    id: 'geonames',
    name: 'GeoNames',
    text: <>Place names from <a href="https://www.geonames.org">GeoNames</a> (CC BY 4.0) help tell a place from a
      scientific name.</>,
  },
  {
    id: 'gnfinder',
    name: 'gnfinder',
    text: <>Names are found in text with <a href="https://github.com/gnames/gnfinder">gnfinder</a> of Global Names.</>,
  },
  {
    id: 'issn',
    name: 'ISSN International Centre',
    text: <>The ISSN-L table of the <a href="https://www.issn.org">ISSN International Centre</a> links the ISSNs of
      one journal.</>,
  },
  {
    id: 'jstage',
    name: 'J-STAGE',
    text: <>Some papers, with their abstracts and dates, come from J-STAGE, the journal platform of the Japan Science and
      Technology Agency (JST). Information from J-STAGE is provided by JST and subject to
      the <a href={JSTAGE_TERMS}>J-STAGE WebAPI terms of use</a>.</>,
  },
  {
    id: 'journals',
    name: 'Journal websites',
    text: 'Many papers come from the journals themselves: their websites, archives (OAI-PMH) and feeds.',
  },
  {
    id: 'openalex',
    name: 'OpenAlex',
    text: <>Journals and papers come from <a href="https://openalex.org">OpenAlex</a> (CC0).</>,
  },
  {
    id: 'pkp',
    name: 'PKP Beacon',
    text: <>The <a href="https://doi.org/10.7910/DVN/OCZNVY">PKP Beacon</a> (CC0) lists journals running Open Journal
      Systems.</>,
  },
  {
    id: 'zobodat',
    name: 'ZOBODAT',
    text: <>Papers of the publication series on <a href="https://www.zobodat.at/">zobodat.at</a>, the Zoological-Botanical
      Database, are read with ZOBODAT's agreement. Garrulus uses their PDFs to find names and keeps them for that; they
      are not passed on. A paper links back to its page at ZOBODAT, and Garrulus shows only the names it found and short
      snippets around them.</>,
  },
].sort((a, b) => a.name.localeCompare(b.name, 'en', { sensitivity: 'base' }));

export function AttributionsPage() {
  usePageTitle('Attributions');
  return (
    <div className={styles.prose}>
      <h1 className={styles.pageTitle}>Attributions</h1>
      <p className={styles.lede}>
        Garrulus is built on the open data of many services. Every paper links to its journal and to the records it came
        from, under "Sources" on its page.
      </p>
      {SOURCES.map((s) => (
        <section key={s.id}>
          <h2 id={s.id}>{s.name}</h2>
          <p>{s.text}</p>
        </section>
      ))}
    </div>
  );
}
