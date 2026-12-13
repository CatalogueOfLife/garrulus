import { useQuery } from '@tanstack/react-query';
import { useEffect } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { getInfo, getXr } from '../api';
import remsen from '../assets/remsen-ubio-2007.jpg';
import { Mark } from '../ui/Mark';
import styles from '../ui/pages.module.css';
import { usePageTitle } from '../usePageTitle';

export function AboutPage() {
  usePageTitle('About');
  const xr = useQuery({ queryKey: ['xr'], queryFn: getXr, staleTime: Infinity });
  // the first publication year comes from the server's configuration (garrulus.first-year)
  const info = useQuery({ queryKey: ['info'], queryFn: getInfo, staleTime: Infinity });
  const { hash } = useLocation();
  useEffect(() => {
    if (hash) document.getElementById(hash.slice(1))?.scrollIntoView();
  }, [hash]);
  return (
    <div className={styles.prose}>
      <h1 className={styles.pageTitle}>About Garrulus</h1>
      <p className={styles.lede}>
        Garrulus is a service of the <a href="https://www.catalogueoflife.org">Catalogue of Life</a>. It follows the journals of biodiversity science, finds scientific
        names in abstracts and in open-access full text, and organises them on the latest Catalogue of Life. You can
        follow taxa, journals, names and taxonomic groups by email digest or Atom feed. All of it feeds a public index of
        names and the literature that uses them.
      </p>

      <h2>How it works</h2>
      <ul>
        <li>
          Journals and papers come from OpenAlex and Crossref, from the journals' own archives (OAI-PMH), Europe PMC and
          the Biodiversity Literature Repository.
        </li>
        {info.data ? <li>Papers published from <b>{info.data.firstYear}</b> on are included; older papers are left out.</li> : null}
        <li>
          Full text comes from the journal, Pensoft, Europe PMC, PubMed Central or OpenAlex where a paper is open. Missing
          abstracts are filled in from open services such as Europe PMC and SciELO.
        </li>
        <li>Names are found with <a href="https://github.com/gnames/gnfinder">gnfinder</a> plus Garrulus' own rules, and each name points at an exact span of the text.</li>
        <li>New names and other nomenclatural acts, such as <i>sp. nov.</i> or <i>comb. nov.</i>, are marked.</li>
        <li>
          Names are matched to the Catalogue of Life
          {xr.data ? <>, currently <a href={`https://www.checklistbank.org/dataset/${xr.data.key}`}><b>{xr.data.alias}</b></a></> : null}.
        </li>
        <li>A name is a main subject of a paper when it matters to the paper; otherwise it is only mentioned.</li>
        <li>Names that occur only in the reference list are left out.</li>
      </ul>
      <p>
        A journal is missing? Signed-in users can suggest it on the <Link to="/journals">journals page</Link>.
      </p>

      <h2 id="levels">Journal levels</h2>
      <p>
        A followed journal gets a level once enough of its papers have been read, measured every night from the titles and
        abstracts of its papers of the last three years; a journal with few papers in Garrulus is measured from a sample
        of its newest articles. <b>Taxonomic</b> journals publish nomenclatural acts (new names, combinations) in at least 5%
        of their papers. <b>Species</b> journals name on average at least one species per paper. <b>Broad</b> journals name
        on average at least one scientific name of any rank, a species, a genus or a family, for every ten papers.
      </p>

      <h2>Name pages and taxon pages</h2>
      <p id="names">
        A <b>name page</b> is about one name as it is written in papers — for example <i>Paussus olcesii</i>. It lists the
        papers that use this spelling, when it first appeared, and where Catalogue of Life places it. Names that COL does
        not know yet, such as newly described species, have name pages too.
      </p>
      <p id="taxa">
        A <b>taxon page</b> is about a taxon in the Catalogue of Life — for example the family Carabidae. It gathers the
        papers about this taxon and everything below it, whatever name the papers use: its species and genera, synonyms
        and misspellings that COL resolves to it. Following a taxon follows all of that.
      </p>
      <p>
        Full text is kept and shown only for open-licensed papers; for other papers Garrulus keeps only the names it found
        and shows a short snippet around each.
      </p>

      <h2 id="history">History</h2>
      <p>
        Garrulus picks up an idea from uBio, the Universal Biological Indexer and Organizer at the Marine Biological
        Laboratory (MBL) in Woods Hole. In 2006 uBio started uBioRSS, a taxonomically intelligent feed reader: it read the
        RSS feeds of several hundred journals and science news sources, found the scientific names in them and placed them
        in a classification, so that anyone could follow the new literature on a group of organisms as a feed
        (<a href="https://doi.org/10.1093/bioinformatics/btm109">Leary et al. 2007</a>). Garrulus does the same with
        today's open sources: open metadata, open full text and the Catalogue of Life.
      </p>

      <h2 id="thanks">Thanks to Dave Remsen</h2>
      <figure className={styles.figure}>
        <img src={remsen} width={340} height={187}
          alt="David Remsen in a green jacket and a woollen hat, standing in a doorway beside the sign “MBL Marine Biological Laboratory, uBio Program”" />
        <figcaption>
          David Remsen at the uBio Program, Woods Hole, 2007. Photo:{' '}
          <a href="https://www.mbl.edu/david-remsen-celebration-life">Marine Biological Laboratory</a>
        </figcaption>
      </figure>
      <p>
        David Remsen (1962–2022) was the systems architect of uBio and one of the people behind uBioRSS. For six
        years until 2012 he worked in Copenhagen as a senior programme officer of the Global Biodiversity Information
        Facility (GBIF), where he led ECAT, GBIF's programme for a catalogue of the names of all known organisms. There he
        and Markus Döring, who builds Garrulus, brought uBio's literature feed, its name finder and other uBio tools to
        GBIF. Back at the MBL he directed its Marine Research Services until he died in December 2022.
      </p>
      <p>
        Much of Garrulus goes back to that work. We thank Dave for his ideas, his work and his engagement for making the
        names of organisms and the literature about them useful to everyone.
      </p>

      <h2 id="contact">Contact</h2>
      <p>
        Found an error, a wrong name or a missing journal, or have a suggestion? Please open an issue on{' '}
        <a href="https://github.com/CatalogueOfLife/garrulus/issues">GitHub</a>, or write to Markus Döring at{' '}
        <a href="mailto:mdoering@gbif.org">mdoering@gbif.org</a>.
      </p>

      <h2>Links</h2>
      <ul>
        <li><Link to="/attributions">Attributions</Link>: the services Garrulus takes its data from</li>
        <li><a href="/api/openapi.yaml">API description</a></li>
        <li><a href="https://www.catalogueoflife.org">catalogueoflife.org</a></li>
        <li><a href="https://github.com/CatalogueOfLife/garrulus">Source code</a></li>
      </ul>
      <div className={styles.aboutMark}><Mark size={120} /></div>
    </div>
  );
}
