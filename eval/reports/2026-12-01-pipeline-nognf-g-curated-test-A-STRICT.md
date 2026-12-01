# pipeline-nognf-g on curated / test (mode A, match STRICT)

Date: 2026-12-01

Documents: 71

Finder: pipeline 0.1.0-SNAPSHOT, config `fa6dfd12098a9c4b1ac4ce02f7c5cd83710c34e1fae805e48817744a80de307d`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 494 | 71 | 128 | 0.874 | 0.794 | 0.832 |
| &nbsp;&nbsp;block:ABSTRACT | 119 | 27 | 20 | 0.815 | 0.856 | 0.835 |
| &nbsp;&nbsp;block:CAPTION | 150 | 3 | 93 | 0.980 | 0.617 | 0.758 |
| &nbsp;&nbsp;block:HEADING | 19 | 0 | 2 | 1.000 | 0.905 | 0.950 |
| &nbsp;&nbsp;block:PARAGRAPH | 176 | 21 | 12 | 0.893 | 0.936 | 0.914 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 21 | 20 | 1 | 0.512 | 0.955 | 0.667 |
| &nbsp;&nbsp;kind:ABBREVIATED | 154 | 0 | 3 | 1.000 | 0.981 | 0.990 |
| &nbsp;&nbsp;kind:BINOMIAL | 167 | 6 | 3 | 0.965 | 0.982 | 0.974 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 1 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 6 | 0 | 3 | 1.000 | 0.667 | 0.800 |
| &nbsp;&nbsp;kind:UNINOMIAL | 167 | 64 | 119 | 0.723 | 0.584 | 0.646 |
| &nbsp;&nbsp;lang:en | 419 | 48 | 124 | 0.897 | 0.772 | 0.830 |
| &nbsp;&nbsp;lang:es | 17 | 11 | 4 | 0.607 | 0.810 | 0.694 |
| &nbsp;&nbsp;lang:fr | 4 | 2 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:pt | 14 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 40 | 10 | 0 | 0.800 | 1.000 | 0.889 |
| &nbsp;&nbsp;stratum:ACTS | 167 | 35 | 116 | 0.827 | 0.590 | 0.689 |
| &nbsp;&nbsp;stratum:BROAD_EN | 42 | 8 | 3 | 0.840 | 0.933 | 0.884 |
| &nbsp;&nbsp;stratum:NON_EN | 20 | 6 | 1 | 0.769 | 0.952 | 0.851 |
| &nbsp;&nbsp;stratum:PENSOFT | 265 | 22 | 8 | 0.923 | 0.971 | 0.946 |
| acts | 48 | 2 | 38 | 0.960 | 0.558 | 0.706 |
| contexts | 15 | 20 | 17 | 0.429 | 0.469 | 0.448 |
| main subject | 6 | 80 | 5 | 0.070 | 0.545 | 0.124 |
| authorship | 58 | 15 | 66 | 0.795 | 0.468 | 0.589 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (30 of 71 recorded)

- `openalex:W4410859805` [UNINOMIAL] bundant at inshore sites throughout the «Pilbara» and Kimberley, and even offshore to Ash
- `openalex:W4410991980` [UNINOMIAL] sa ferganaensis Sheraliev & Peng, 2021 («Teleostei»: Nemacheilidae)
- `openalex:W4411158793` [UNINOMIAL]  RA site, La Junquera – Camp Altiplano («Murcia», Spain), the workflow enabled fine-scal
- `openalex:W4414511084` [UNINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda», Brachyura, Pilumnidae) based on molecu
- `openalex:W4413210974` [BINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera» × Elaeis guineensis (O×G), presentan va
- `openalex:W4416959617` [UNINOMIAL] lax dendrophila Belle, 1984, en Guyane («Odonata» : Libellulidae)
- `pensoft:zookeys.1229.138920` [UNINOMIAL] «Mesosoma». Mesoscutum slightly swollen, straight 
- `pensoft:zookeys.1285.182943` [INFRAGENERIC] known from the arid environments of the «Atacama (Chile)» and Sechura (Peru) deserts.
- `pensoft:bdj.13.e146229` [UNINOMIAL] observed on a leaf of Pueraria montana («Fabaceae») growing on a sunny, grassy hill (Fig. 
- `pensoft:bdj.14.e190624` [UNINOMIAL] ientificName: Cervaphis quercus; class: «Insecta»; order: Hemiptera; family: Aphididae; g
- `pensoft:phytokeys.271.181141` [BINOMIAL]  is currently only known from the Cerro «Candelaria reserve» near Río Verde in Bosque Protector Cerr
- `pensoft:mycokeys.130.183564` [UNINOMIAL] itary and scattered, black, unilocular. «Peridium» 20–35 μm wide, composed of two layers, 
- `pensoft:bdj.12.e123575` [UNINOMIAL] gates atratulus (Schenck, 1852); order: «Hymenoptera»; family: Formicidae; taxonRank: species
- `pensoft:zookeys.1264.165241` [UNINOMIAL] ay 2024; Jiehong Ji leg.; ZJNU SCKJ102. «Paratype». China • 3 females; same data as for ho
- `pensoft:phytokeys.274.183749` [UNINOMIAL] lous hairs and sparse, glandular hairs. «Calyx» narrowly campanulate, 5.0–8.0 mm long, 
- `pensoft:zookeys.1223.137184` [UNINOMIAL]  Aug. 2024; Shuo Liu leg.; KIZ 2024083. «Paratype». China • ♀; same locality; 24 Aug. 2024
- `pensoft:mycokeys.124.171541` [UNINOMIAL] Basidioma small to medium-sized. «Pileus» 28–42 mm in diam., conical, with acumin
- `pensoft:zookeys.1274.141366` [UNINOMIAL] e World (MEOW), and size range of world «Syrrhoe» species.
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] 5. Nitrospinia** cl. n. Cavalier-Smith («Nitrospinaceae»: Nitrospina) Subphylum 2. Acidobacteria
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  DNA-barcodes of species of C. subgenus «Telamonia» in the public sequence databases. This 
- `openalex:W4403772617` [UNINOMIAL] ter, 1838, and Dictyocotes Kéler, 1940 («Phthiraptera»: Ischnocera), with descriptions of four
- `openalex:W4403399836` [UNINOMIAL] f the genus Schizotetranychus Trägårdh («Prostigmata»: Tetranychidae) from Saudi Arabia with 
- `openalex:W4405773338` [UNINOMIAL] Revision of the genus Amicula («Mollusca»: Polyplacophora: Mopaliidae)
- `openalex:W4403485334` [UNINOMIAL] Columnea conopurpurea («Gesneriaceae»), a New Pendulous Epiphytic Species fro
- `openalex:W4392694265` [UNINOMIAL] ee new species of Protoancylodiscoides («Monogenea»: Dactylogyridae) and biogeography of th
- `openalex:W4415449747` [UNINOMIAL] Cinco especies nuevas de Aniba («Lauraceae») de Colombia
- `openalex:W4410859805` [UNINOMIAL] nshore sites throughout the Pilbara and «Kimberley», and even offshore to Ashmore Reef. Phy
- `openalex:W4410991980` [UNINOMIAL] nsis Sheraliev & Peng, 2021 (Teleostei: «Nemacheilidae»)
- `openalex:W4414511084` [UNINOMIAL] ives of Pilumnus Leach, 1816 (Decapoda, «Brachyura», Pilumnidae) based on molecular markers
- `openalex:W4413210974` [BINOMIAL] s interespecíficos de Elaeis oleifera × «Elaeis guineensis» (O×G), presentan variabilidad genética 

## False negatives (30 of 128 recorded)

- `openalex:W4414511084` [UNINOMIAL] «Pilumnus» is a highly speciose brachyuran crab ge
- `openalex:W4408296502` [BINOMIAL]  such planning for the European bison ( «Bison bonasus» ), Europe's largest land mammal current
- `openalex:W4413210974` [TRINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera × Elaeis guineensis» (O×G), presentan variabilidad genética 
- `pensoft:zookeys.1256.162903` [UNINOMIAL] klist of the Indo-Australian species of «Glossamegilla» and specimen photography
- `pensoft:zookeys.1280.182768` [UNINOMIAL] stan, and (iii) the western and central «Himalaya» of Nepal. Notably, the Himalayan clades
- `pensoft:mycokeys.130.183564` [UNINOMIAL] The epithet refers to the host genus “«Swietenia»”, from which the fungus was collected.
- `pensoft:zookeys.1216.135258` [UNINOMIAL] «Aruga» Holmes, 1908
- `pensoft:mycokeys.124.171541` [TRINOMIAL] Bayesian inference analysis of «Entoloma subg. Cubospora» based on ITS, LSU, rpb2, and tef1 seque
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] phyly, that many 'rDNA-phyla' belong in «Proteobacteria», and reveal robust new phyla Synthermot
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] leneck that hinders the study of fungi. «Cortinarius» is the largest genus of Agaricales with
- `openalex:W4394689792` [BINOMIAL] ma dongtingense sp. nov. belongs to the «section Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `openalex:W4414511084` [TRINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda, Brachyura, Pilumnidae») based on molecular markers, with comme
- `pensoft:zookeys.1256.162903` [UNINOMIAL] to the checklist of the Indo-Australian «Glossamegilla» was compiled by examining the RMNH coll
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  Synthermota and Aquithermota. Monoderm «Posibacteria» and Mollicutes (two separate wall losse
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] ce as many as the largest type study of «Cortinarius» so far (Liimatainen et al. 2014). We we
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `pensoft:zookeys.1256.162903` [UNINOMIAL] plete and comprehensive overview of the «Glossamegilla» known to the Indo-Australian Archipelag
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] etic: multiple outer membrane losses in «Endobacteria» occurred separately from Actinobacteria
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] ars old. This shows that most available «Cortinarius» type specimens can likely be sequenced 
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `pensoft:zookeys.1256.162903` [UNINOMIAL] Label information of «Glossamegilla» species of the RMNH (entire collection)
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] sters and rooted between Filarchaeota (=«Proteoarchaeota», including 'Asgardia') and Euryarchaeot
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] ing the reliably of barcoded species of «Cortinarius», subgen. Telamonia in the public sequen
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] teoarchaeota, including 'Asgardia') and «Euryarchaeota» sensu-lato (including ultrasimplified '
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] wo-domain trees group eukaryotes within «Planctobacteria», and archaebacteria with Planctobacteri
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] ortinaires series for identification of «Cortinarius». However, the individual descriptions o
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  of key pre-neomuran characters favours «Planctobacteria» only as ancestral to neomura, which app
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED]  of reliable DNA-barcodes of species of «C. subgenus Telamonia» in the public sequence databases. This 
