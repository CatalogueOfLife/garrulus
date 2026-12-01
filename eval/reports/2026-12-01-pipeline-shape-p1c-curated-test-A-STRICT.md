# pipeline-shape-p1c on curated / test (mode A, match STRICT)

Date: 2026-12-01

Documents: 71

Finder: pipeline 0.1.0-SNAPSHOT, config `7f29abb480b8218c6c1391b9f5a733d0e9c2015c8051c97a6fd1aaeee47bf15f`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 497 | 70 | 125 | 0.877 | 0.799 | 0.836 |
| &nbsp;&nbsp;block:ABSTRACT | 121 | 24 | 18 | 0.834 | 0.871 | 0.852 |
| &nbsp;&nbsp;block:CAPTION | 150 | 3 | 93 | 0.980 | 0.617 | 0.758 |
| &nbsp;&nbsp;block:HEADING | 20 | 0 | 1 | 1.000 | 0.952 | 0.976 |
| &nbsp;&nbsp;block:PARAGRAPH | 176 | 23 | 12 | 0.884 | 0.936 | 0.910 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 21 | 20 | 1 | 0.512 | 0.955 | 0.667 |
| &nbsp;&nbsp;kind:ABBREVIATED | 154 | 0 | 3 | 1.000 | 0.981 | 0.990 |
| &nbsp;&nbsp;kind:BINOMIAL | 168 | 5 | 2 | 0.971 | 0.988 | 0.980 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 1 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 6 | 0 | 3 | 1.000 | 0.667 | 0.800 |
| &nbsp;&nbsp;kind:UNINOMIAL | 169 | 64 | 117 | 0.725 | 0.591 | 0.651 |
| &nbsp;&nbsp;lang:en | 422 | 46 | 121 | 0.902 | 0.777 | 0.835 |
| &nbsp;&nbsp;lang:es | 17 | 10 | 4 | 0.630 | 0.810 | 0.708 |
| &nbsp;&nbsp;lang:fr | 4 | 2 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:pt | 14 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 40 | 12 | 0 | 0.769 | 1.000 | 0.870 |
| &nbsp;&nbsp;stratum:ACTS | 167 | 32 | 116 | 0.839 | 0.590 | 0.693 |
| &nbsp;&nbsp;stratum:BROAD_EN | 44 | 8 | 1 | 0.846 | 0.978 | 0.907 |
| &nbsp;&nbsp;stratum:NON_EN | 20 | 6 | 1 | 0.769 | 0.952 | 0.851 |
| &nbsp;&nbsp;stratum:PENSOFT | 266 | 24 | 7 | 0.917 | 0.974 | 0.945 |
| acts | 48 | 2 | 38 | 0.960 | 0.558 | 0.706 |
| contexts | 15 | 21 | 17 | 0.417 | 0.469 | 0.441 |
| main subject | 6 | 80 | 5 | 0.070 | 0.545 | 0.124 |
| authorship | 59 | 15 | 66 | 0.797 | 0.472 | 0.593 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (30 of 70 recorded)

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
- `pensoft:mycokeys.130.183564` [UNINOMIAL] itary and scattered, black, unilocular. «Peridium» 20–35 μm wide, composed of two layers, 
- `pensoft:bdj.12.e123575` [UNINOMIAL] gates atratulus (Schenck, 1852); order: «Hymenoptera»; family: Formicidae; taxonRank: species
- `pensoft:zookeys.1264.165241` [UNINOMIAL] ay 2024; Jiehong Ji leg.; ZJNU SCKJ102. «Paratype». China • 3 females; same data as for ho
- `pensoft:mycokeys.110.136844` [BINOMIAL] ard the substrate, sulcate or glabrous. «Ostiolum periphysate». Ascomatal wall leathery to carbonaceou
- `pensoft:phytokeys.274.183749` [UNINOMIAL] lous hairs and sparse, glandular hairs. «Calyx» narrowly campanulate, 5.0–8.0 mm long, 
- `pensoft:zookeys.1223.137184` [UNINOMIAL]  Aug. 2024; Shuo Liu leg.; KIZ 2024083. «Paratype». China • ♀; same locality; 24 Aug. 2024
- `pensoft:mycokeys.124.171541` [UNINOMIAL] Basidioma small to medium-sized. «Pileus» 28–42 mm in diam., conical, with acumin
- `pensoft:zookeys.1274.141366` [UNINOMIAL] e World (MEOW), and size range of world «Syrrhoe» species.
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] 5. Nitrospinia** cl. n. Cavalier-Smith («Nitrospinaceae»: Nitrospina) Subphylum 2. Acidobacteria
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
- `openalex:W4416959617` [UNINOMIAL] phila Belle, 1984, en Guyane (Odonata : «Libellulidae»)

## False negatives (30 of 125 recorded)

- `openalex:W4414511084` [TRINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda, Brachyura, Pilumnidae») based on molecular markers, with comme
- `openalex:W4413210974` [TRINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera × Elaeis guineensis» (O×G), presentan variabilidad genética 
- `pensoft:zookeys.1256.162903` [UNINOMIAL] klist of the Indo-Australian species of «Glossamegilla» and specimen photography
- `pensoft:zookeys.1280.182768` [UNINOMIAL] stan, and (iii) the western and central «Himalaya» of Nepal. Notably, the Himalayan clades
- `pensoft:mycokeys.130.183564` [UNINOMIAL] The epithet refers to the host genus “«Swietenia»”, from which the fungus was collected.
- `pensoft:mycokeys.124.171541` [TRINOMIAL] Bayesian inference analysis of «Entoloma subg. Cubospora» based on ITS, LSU, rpb2, and tef1 seque
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] phyly, that many 'rDNA-phyla' belong in «Proteobacteria», and reveal robust new phyla Synthermot
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] leneck that hinders the study of fungi. «Cortinarius» is the largest genus of Agaricales with
- `openalex:W4394689792` [BINOMIAL] ma dongtingense sp. nov. belongs to the «section Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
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
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lass 3. Coriobacteriia König 2013 (e.g. «Atopobium», Olsenella, Slackia, Cryptobacterium) C
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] problems, even in difficult groups like «C. subgenus Telamonia», can be solved and consequently identif
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] oleophila Suzuki and Whitman 2013 (e.g. «Rubrobacter», Conexibacter) Phylum 2. Endobacteria C
