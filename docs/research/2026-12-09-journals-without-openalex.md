# Journals Garrulus cannot harvest: routes beyond OpenAlex and Crossref

Date: 2026-12-09. Input to `docs/superpowers/specs/2026-12-09-m6d-feeds-and-reach-design.md` (M6d) and the coming M6e
design (per-site HTML adapters).

## Method

The journals that published new species in 2025 (`mdoering/new-species-2025`, `data/lists/journals_2025.tsv`, 1,029
journals) were matched against garrulus.app on 2026-12-08 and the missing ones added. 173 journals with 2,261 new
species of 2025 remain that no layer can harvest: no OpenAlex record, no Crossref DOIs since 2024, no working route
(65 of them without an ISSN). Six research agents checked each of them by web search and polite fetches of public pages
(Garrulus's own User-Agent, a few requests per site, no retries after a refusal, nothing from zobodat.at): platform,
OAI-PMH, feeds, DOI registration agency, repositories, TOC structure, licence, robots.txt and opt-outs.

- `2026-12-09-journals-without-openalex.tsv`: one row per journal (the columns below), e-mail addresses removed.
- `2026-12-09-html-adapter-sites.md`: the 20 largest HTML-adapter sites in depth (URL patterns, selectors tested on
  fetched pages, change and breakage signals), with a synthesis of patterns.
- `2026-12-09-feeds-and-scrapers-prior-art.md`: Zotero translators, ftr-site-config, RSS-Bridge, Scrapy contracts,
  feed formats, robots.txt (RFC 9309), TDMRep and aipref, with a recommendation for Garrulus.

Columns of the TSV: `journalID title_in species2025 full_title issn publisher homepage active_latest platform oai_base
oai_set oai_formats feed_url doi_prefix_ra aggregators toc_html licence robots route confidence page_kinds
new_issue_signal notes`. The first 80 journals (by species) have no `page_kinds`/`new_issue_signal`. Values marked
"verify" in the notes are unconfirmed.

## Results by route

| Route | Journals | 2025 species |
|---|---|---|
| HTML adapter (no structured route) | 48 | 910 |
| Print only, nothing online | 59 | 759 |
| OAI-PMH | 11 | 223 |
| Zenodo (outside BLR's community, or Zenodo DOIs) | 17 | 184 |
| Aggregator (J-STAGE, archive.org, Dialnet, BioOne) | 8 | 74 |
| RSS/Atom | 7 | 61 |
| Crossref after all (Garrulus had the wrong or no ISSN) | 9 | 16 |
| ZOBODAT (waiting for the 2026-12-18 call) | 2 | 10 |
| Unknown | 5 | 9 |
| DOI at another agency (mEDRA, Airiti) | 1 | 6 |
| J-STAGE | 4 | 5 |
| DataCite | 2 | 4 |

Sites that refuse automated clients (403/406, bot challenges, robots.txt) were recorded as such and not fetched again:
among them the Australasian Journal of Herpetology (smuggled.com, 406), Folia Conchyliologica, Zoological Systematics
(Magtech site, 403), CactusWorld, palms.org, Paysonia's DSpace.

## Structured routes found

Endpoints and configs as the research found them; each is checked again (`VERIFY_ROUTE`) when it is added.

| Route | Journal | ISSN | 2025 species | Endpoint / config as found |
|---|---|---|---|---|
| OAI | The Taxonomic Report of the International Lepidoptera Survey | 2643-4806 (online); 2643-4776 (print) | 128 | https://digitalcommons.unl.edu/do/oai/ set publication:taxrpt |
| OAI | Baltic Journal of Coleopterology | 1407-8619 | 58 | https://bjc.sggw.edu.pl/oai set bjc (articles: bjc:ART) |
| OAI | Cainozoic Research | 1570-0399 (from MODS records) | 12 | https://natuurtijdschriften.nl/oai (Identify ok: 'Natuurtijdschriften OAIPMH Feed') set none: ListSets answers noRecordsMatch; filter records by dc:source 'Cainozoic Research vol. ...' (oai_dc) or mods relatedItem host … |
| OAI | Erforschung biologischer Ressourcen der Mongolei / Explorat… | 0440-1298 | 7 | http://digitalcommons.unl.edu/do/oai/ (Identify OK: DigitalCommons@University of Nebraska - Lincoln) set publication:biolmongol (304 records, verified) |
| OAI | Nemus. Revista de l'Ateneu de Natura | 1697-2694 (print); 2386-3803 (online) | 6 | https://raco.cat/index.php/Nemus/oai set Nemus (journal-specific OAI base, so no set needed) |
| OAI | Bulletin of the National Museum of Natural History, Malta | not found | 5 | https://www.um.edu.mt/library/oar/oai/request set com_123456789_125980 |
| OAI | Biologia Serbica | 2334-6590 (print); 2334-766X (online) | 3 | https://journal.pmf.uns.ac.rs/index.php/biologiaserbica/oai set biologiaserbica (sections e.g. biologiaserbica:OA, :SC) |
| OAI | Amphibian & Reptile Conservation | 1525-9153 | 1 | https://amphibian-reptile-conservation.org/manuscript/index.php/arc/oai set arc (also arc:ART, arc:Art, arc:RArt, arc:Oart) |
| OAI | Gorteria – Dutch Botanical Archives | 2542-8578 (online), 0017-2294 (print, i… | 1 | https://natuurtijdschriften.nl/oai set none (ListSets: noRecordsMatch); filter dc:source 'Gorteria vol. NN no. N' |
| OAI | Paysonia | 2378-0665 | 1 | https://aurora.auburn.edu/oai/request (expected; not reachable) set collection 11200/50706 |
| OAI | Monografies de la Societat d'Història Natural de les Balears |  | 1 | https://ibdigital.uib.es/greenstone/oaiserver set monografiesHistoriaNatural |
| ZENODO/BLR | Basteria | 0005-6219 | 61 | https://repository.naturalis.nl/oai (Naturalis, oai_dc/mods/nl_didl/oai_openaire, no sets) does NOT serve Basteria: its 89(1-2) records answer status=deleted ; Zenodo: all vol. 90 articles (owner 1580195, CC BY 4.0, jou… |
| ZENODO/BLR | Journal of Biodiversity and Conservation (JBC) | 2457-0761 | 15 | Zenodo: 8 records with journal title 'Journal of Biodiversity and Conservation' (CC BY 4.0); community 'jbc' holds 1 record (2021) |
| ZENODO/BLR | ZooNova - Occasional papers in Zoology | 1759-0116 (online), 2517-2751 (print) | 15 | Zenodo community 'zoonova' (53 records) with journal metadata (title, issue, pages) |
| ZENODO/BLR | Faunitaxys. Revue de Faunistique, Taxonomie et Systématique… | 2269-6016; 2970-4960 (per ZooBank/Plazi) | 15 | Zenodo community 'faunitaxys' (143 article records, CC BY 4.0); Plazi/BLR treatments in biosyslit |
| ZENODO/BLR | Catharsius La Revue (Nouvelle Série) | none found | 13 | Zenodo: 49 records with journal title 'Catharsius La Revue (N.S.)' or 'Catharsius La Revue', no community |
| ZENODO/BLR | Besoiro | 1267-2157 | 9 | Zenodo: journal.title:Besoiro gives 3 records (2020, 2025 no.32, 2025 no.33), no community |
| ZENODO/BLR | Cactologia Phantastica | 2590-3403 | 9 | Zenodo community 'cactologia' (47 records, journal metadata, CC-BY-4.0) |
| ZENODO/BLR | Halteres | p 0973-1555, e 2348-7372 | 8 | Zenodo: article records with journal title/volume/pages, CC-BY-4.0, no community; Plazi treatments in biosyslit (vol. 15 created 2026-05); BHL/archive.org back issues (bhl-blr) |
| ZENODO/BLR | Journal of the Ocean Science Foundation (JOSF) | 1937-7835 | 8 | Zenodo: 254 records with journal title/volume, CC-BY-4.0, no community |
| ZENODO/BLR | Iberus (revista de la Sociedad Española de Malacología) | 0212-3010 | 7 | Zenodo community 'ibermalaco' (Malacología Ibérica, 658 records, journal title/volume, CC-BY-4.0); BHL/archive.org back issues |
| ZENODO/BLR | Cathaica: Chinese Journal of Malacodiversity | 2755-9653 (print); 2755-9661 (online) | 6 | Zenodo (own community 'cathaica', NOT biosyslit); IMIS/marineinfo |
| ZENODO/BLR | Soothsayer: Journal of Mantodea Research | none found (issues carry ISBNs) | 6 | Zenodo; ZooBank |
| ZENODO/BLR | Humanity space. International almanac (Гуманитарное простра… | 2226-0773 | 5 | Zenodo; RSCI/eLibrary.ru and CyberLeninka (per the journal) |
| ZENODO | Notulae Algarum | 2009-8987 | 3 | Zenodo community biosyslit (~107 records, Plazi uploads) |
| ZENODO | Annals of the Upper Silesian Museum in Bytom, Entomology | 2544-039X (online); ISSN-L 0867-1966 | 2 | Zenodo (journal deposits every article itself; 136 records, no community) |
| ZENODO | Geomare Zoologica |  | 1 | Zenodo |
| ZENODO | Zoolentia |  | 1 | Zenodo |
| DATACITE | Bulletin de la Société Herpétologique de France | 0754-9962 | 3 | 10.48716 (DataCite), e.g. 10.48716/bullshf.186-3 |
| DATACITE | Klapalekiana | 1210-6100 | 1 | 10.83318 DataCite (client cse.oxtiat, 2499 DOIs, publisher 'Česká Společnost Entomologická') |
| JSTAGE | Edaphologia | 0389-1445 (print); 2189-8499 (online) | 2 | 10.20695 (JaLC), e.g. 10.20695/edaphologia.116.0_1 ; J-STAGE cdjournal edaphologia |
| JSTAGE | Bulletin of the National Museum of Nature and Science, Seri… | 2434-091X (online), 1881-9052 (print) | 1 | 10.50826 JaLC ; J-STAGE |
| JSTAGE | Bulletin of the National Museum of Nature and Science, Seri… | 2434-091X (online), 1881-9052 (print) | 1 | 10.50826 JaLC ; J-STAGE |
| JSTAGE | Journal of Protistology | 2433-412X (online) | 1 | 10.18980 JaLC (e.g. 10.18980/jop.e007) ; J-STAGE |
| RSS | Journal of the Belgian Arachnological Society (Arachnologia… | 2795-8957 | 29 | https://belgianspiders.be/feed/ (WordPress RSS; one post per volume year with links to the whole-issue PDFs, e.g. /wp-content/uploads/2025/08/JBAS-40-1-2025.pdf; no article-level items or abstracts) |
| RSS | Giornale Italiano di Entomologia | 0392-7296 | 16 | https://giornaleitalianodientomologia.blogspot.com/feeds/posts/default (Atom, verified, 212 posts; also ?alt=rss) |
| RSS | Ephemera (revue scientifique dédiée aux insectes aquatiques) | e 3077-8549 (input 1473-2866 not confir… | 9 | https://ephemera.insectes.org/publication/feed/ (RSS 2.0, 10 items, articles only; title, link, pubDate, full abstract in description/content; dc:creator is the site editor, not the authors; no DOI) |
| RSS | Richardiana | 1626-3596 | 3 | https://richardiana.jardinbotaniquedeguyane.com/feed/ |
| RSS | Suara Serangga Papua (SUGAPA) | 1978-9807 | 2 | https://www.sugapa.org/feed/ |
| RSS | Botanicheskii Zhurnal (Ботанический журнал) | 0006-8136 (print), 2658-6339 (online); … | 1 | none (/oai redirects to index) ; https://journals.eco-vector.com/0006-8136/gateway/plugin/WebFeedGatewayPlugin/atom (also /rss, /rss2): current issue, per article |
| RSS | Taxonomy and Biosystematics | 3115-9001 (online) | 1 | https://tbj.ui.ac.ir/ju.rss |
| AGGREGATOR | Japanese Journal of Systematic Entomology | 1341-1160 (print); 2759-9884 (online) | 39 | J-STAGE; a few author Zenodo deposits; older BLR treatments |
| AGGREGATOR | Acta Malacologica Inquisitionis (Journal of Malacological R… | e 2950-2055 | 10 | archive.org (items acta-malacologia-inquisitionis-*, collection opensource, uploader [email]; some items Public Domain Mark); marineinfo.org |
| AGGREGATOR | Venus (Journal of the Malacological Society of Japan) | p 1348-2955, e 2189-7697 (input 2433-06… | 8 | J-STAGE; JaLC; CiNii |
| AGGREGATOR | The Coleopterists Society Monographs, Patricia Vaurie Serie… | as The Coleopterists Bulletin p 0010-06… | 7 | Crossref; BioOne |
| AGGREGATOR | Acta Phytotaxonomica et Geobotanica | 1346-7565 (print); 2189-7042 (online); … | 4 | J-STAGE (WebAPI verified: https://api.jstage.jst.go.jp/searchapi/do?service=3&cdjournal=apg&vol=NN gives title, authors, pages, DOI, ISSNs) |
| AGGREGATOR | Braueria | 1026-3632 | 3 | ZOBODAT hosts PDFs (BRA_<vol>_<pages>.pdf, from search results; not fetched) |
| AGGREGATOR | Folia Botanica Extremadurensis | 1887-6587 | 2 | Dialnet (per-article PDFs; Dialnet OAI-PMH https://dialnet.unirioja.es/oai/OAIHandler), ResearchGate, RJB bibdigital (old) |
| AGGREGATOR | Revista gaditana de Entomología | 2172-2595 | 1 | archive.org (221 items titled 'Rg E Vol ...', uploader [email], creator A. Verdugo); Dialnet; old volumes on zin.ru |
| CROSSREF | Biologija | 1392-0146 (print); 2029-0578 (online) | 3 | https://lmaleidykla.lt/ojs/index.php/biologija/oai set biologija ; 10.6001 (Crossref) e.g. 10.6001/biologija.2025.71.1.1 |
| CROSSREF | Journal of the International Heteropterists' Society | 3021-1182 | 3 | https://mapress.com/jihs/oai set jihs ; 10.11646 (Crossref), e.g. 10.11646/jihs.2.1.1 |
| CROSSREF | Zoologicheskii Zhurnal / Russian Journal of Zoology | 3034-5456 (current, Crossref); 0044-513… | 2 | 10.7868 (Crossref), e.g. 10.7868/S30345456…; older 10.31857 |
| CROSSREF | International Journal of Nature and Life Sciences (IJNLS) | 2602-2397 (online); 2602-2478 | 2 | https://dergipark.org.tr/api/public/oai/ set ijnls ; 10.47947 (Crossref), e.g. 10.47947/ijnls.<id> |
| CROSSREF | Sistematicheskie zametki po materialam Gerbariya im. P.N. K… | 2076-4103; 2411-1635 | 2 | 10.17223 (Crossref), e.g. 10.17223/20764103.<no>.<k> |
| CROSSREF | Papahou: Records of the Auckland Museum (formerly Records o… | 3021-3576 (Papahou); earlier 1174-9202 … | 1 | https://papahou.arphahub.com/oai.php set papahou ; 10.32912 Crossref |
| CROSSREF | Historia naturalis bulgarica | 0205-3640 (print), 2603-3186 (online) | 1 | 10.48027 Crossref (e.g. 10.48027/hnb.47.061) |
| CROSSREF | Microbiology (Mikrobiologiya) | 0026-2617 (print), 1608-3237 (online); … | 1 | Crossref |
| CROSSREF | Papéis Avulsos de Zoologia | 0031-1049 (print), 1807-0205 (online) | 1 | 10.11606 Crossref (10.11606/1807-0205/2025.65.010) |
| DOI_OTHER_RA | PalmArbor | 2690-3245 (online) | 6 | 10.21414 DataCite (client cdl.cdl, EZID; publisher field 'PalmArbor, University of California, Division of Agriculture and Natural Resources') |
