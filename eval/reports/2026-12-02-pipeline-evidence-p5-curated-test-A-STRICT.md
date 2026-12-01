# pipeline-evidence-p5 on curated / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 71

Finder: pipeline 0.1.0-SNAPSHOT, config `2d645abfa2d3c48f48dc2ca7288dc33eeae7175fb9e65c9da80119708ed14987`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 552 | 89 | 70 | 0.861 | 0.887 | 0.874 |
| &nbsp;&nbsp;block:ABSTRACT | 124 | 25 | 15 | 0.832 | 0.892 | 0.861 |
| &nbsp;&nbsp;block:CAPTION | 191 | 3 | 52 | 0.985 | 0.786 | 0.874 |
| &nbsp;&nbsp;block:HEADING | 21 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 186 | 36 | 2 | 0.838 | 0.989 | 0.907 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 1 | 0 | 0.900 | 1.000 | 0.947 |
| &nbsp;&nbsp;block:TITLE | 21 | 24 | 1 | 0.467 | 0.955 | 0.627 |
| &nbsp;&nbsp;kind:ABBREVIATED | 157 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;kind:BINOMIAL | 168 | 11 | 2 | 0.939 | 0.988 | 0.963 |
| &nbsp;&nbsp;kind:TRINOMIAL | 7 | 0 | 2 | 1.000 | 0.778 | 0.875 |
| &nbsp;&nbsp;kind:UNINOMIAL | 220 | 78 | 66 | 0.738 | 0.769 | 0.753 |
| &nbsp;&nbsp;lang:en | 477 | 59 | 66 | 0.890 | 0.878 | 0.884 |
| &nbsp;&nbsp;lang:es | 17 | 11 | 4 | 0.607 | 0.810 | 0.694 |
| &nbsp;&nbsp;lang:fr | 4 | 2 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:pt | 14 | 1 | 0 | 0.933 | 1.000 | 0.966 |
| &nbsp;&nbsp;lang:und | 40 | 16 | 0 | 0.714 | 1.000 | 0.833 |
| &nbsp;&nbsp;stratum:ACTS | 216 | 38 | 67 | 0.850 | 0.763 | 0.804 |
| &nbsp;&nbsp;stratum:BROAD_EN | 44 | 7 | 1 | 0.863 | 0.978 | 0.917 |
| &nbsp;&nbsp;stratum:NON_EN | 20 | 7 | 1 | 0.741 | 0.952 | 0.833 |
| &nbsp;&nbsp;stratum:PENSOFT | 272 | 37 | 1 | 0.880 | 0.996 | 0.935 |
| acts | 48 | 2 | 38 | 0.960 | 0.558 | 0.706 |
| contexts | 15 | 21 | 17 | 0.417 | 0.469 | 0.441 |
| main subject | 6 | 84 | 5 | 0.067 | 0.545 | 0.119 |
| authorship | 59 | 15 | 67 | 0.797 | 0.468 | 0.590 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (30 of 89 recorded)

- `openalex:W4410859805` [UNINOMIAL] bundant at inshore sites throughout the «Pilbara» and Kimberley, and even offshore to Ash
- `openalex:W4410991980` [UNINOMIAL] sa ferganaensis Sheraliev & Peng, 2021 («Teleostei»: Nemacheilidae)
- `openalex:W4414511084` [UNINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda», Brachyura, Pilumnidae) based on molecu
- `openalex:W4413210974` [BINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera» × Elaeis guineensis (O×G), presentan va
- `openalex:W7216840899` [UNINOMIAL] una e Persistência de Atropelamentos na «Rodovia» SP-320 (SP)
- `openalex:W4416959617` [UNINOMIAL] lax dendrophila Belle, 1984, en Guyane («Odonata» : Libellulidae)
- `pensoft:zookeys.1285.182943` [BINOMIAL] gular postero-medial projection, and 3) «U-shaped gnathos». Among the South American Gnorimoschemi
- `pensoft:bdj.13.e146229` [UNINOMIAL] observed on a leaf of Pueraria montana («Fabaceae») growing on a sunny, grassy hill (Fig. 
- `pensoft:bdj.14.e190624` [UNINOMIAL] ientificName: Cervaphis quercus; class: «Insecta»; order: Hemiptera; family: Aphididae; g
- `pensoft:zookeys.1256.162903` [UNINOMIAL] on tube. Photographs were stacked using «Helicon» Focus B (HeliconSoft, Ukraine) and plat
- `pensoft:zookeys.1280.182768` [UNINOMIAL]  s.s. and the Nepalese lineage) and the «Hazara» lineage show deeper within-lineage subs
- `pensoft:mycokeys.130.183564` [UNINOMIAL] «Saprobic» on dead twigs of Thalictrum sp. Sexual 
- `pensoft:bdj.12.e123575` [UNINOMIAL] gates atratulus (Schenck, 1852); order: «Hymenoptera»; family: Formicidae; taxonRank: species
- `pensoft:mycokeys.110.136844` [BINOMIAL] ard the substrate, sulcate or glabrous. «Ostiolum periphysate». Ascomatal wall leathery to carbonaceou
- `pensoft:zookeys.1223.137184` [UNINOMIAL]  Aug. 2024; Shuo Liu leg.; KIZ 2024083. «Paratype». China • ♀; same locality; 24 Aug. 2024
- `pensoft:mycokeys.124.171541` [UNINOMIAL] «Pileus» greyish yellow, with acuminate papilla 
- `pensoft:zookeys.1274.141366` [UNINOMIAL] e World (MEOW), and size range of world «Syrrhoe» species.
- `doi:10.1007/s00709-019-01442-7` [BINOMIAL] uran N-linked glycoprotein coats/walls. «Misinterpreting long» stems connecting clade neomura to eubac
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] arcoded species of Cortinarius, subgen. «Telamonia» in the public sequence databases. Also 
- `openalex:W4394689792` [UNINOMIAL] Gyrosigma dongtingense sp. nov. («Bacillariophyta») from Dongting Lake, China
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

## False negatives (30 of 70 recorded)

- `openalex:W4414511084` [TRINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda, Brachyura, Pilumnidae») based on molecular markers, with comme
- `openalex:W4413210974` [TRINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera × Elaeis guineensis» (O×G), presentan variabilidad genética 
- `pensoft:zookeys.1256.162903` [UNINOMIAL] to the checklist of the Indo-Australian «Glossamegilla» was compiled by examining the RMNH coll
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] phyly, that many 'rDNA-phyla' belong in «Proteobacteria», and reveal robust new phyla Synthermot
- `doi:10.1007/s13225-020-00459-1` [BINOMIAL] bly of barcoded species of Cortinarius, «subgen. Telamonia» in the public sequence databases. Also 
- `openalex:W4394689792` [BINOMIAL] ma dongtingense sp. nov. belongs to the «section Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  Synthermota and Aquithermota. Monoderm «Posibacteria» and Mollicutes (two separate wall losse
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] etic: multiple outer membrane losses in «Endobacteria» occurred separately from Actinobacteria
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] sters and rooted between Filarchaeota (=«Proteoarchaeota», including 'Asgardia') and Euryarchaeot
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] teoarchaeota, including 'Asgardia') and «Euryarchaeota» sensu-lato (including ultrasimplified '
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] wo-domain trees group eukaryotes within «Planctobacteria», and archaebacteria with Planctobacteri
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  of key pre-neomuran characters favours «Planctobacteria» only as ancestral to neomura, which app
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] g. Rubrobacter, Conexibacter) Phylum 2. «Endobacteria» Cavalier-Smith 1998 as subphylum stat. 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] diderm classes D; monoderms M) Class 1. «Halanaerobiia» cl. n. Cavalier-Smith (e.g. Halanaerobi
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] mith (the negibacterial sister group to «Endobacteria») Infrakingdom 1. Thermobacteria* infrak
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] yl. n. Cavalier-Smith 2019 Subphylum 1. «Synergistetes»** subphyl. n. Cavalier-Smith. Sole clas
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] osta 2002. (e.g. Meiothermus) Phylum 3. «Fusobacteria» Garrity and Holt 2012. Sole class Fusob
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] mith 2019 (sister group to infrakingdom «Gracilicutes») Class 1. Aquificia** cl. n. Cavalier-S
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] .g. Thermodesulfatator) Infrakingdom 2. «Gracilicutes»* Cavalier-Smith 2006 Parvkingdom 1. Pro
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] tes* Cavalier-Smith 2006 Parvkingdom 1. «Proteobacteria» parvk. n. Cavalier-Smith. Description a
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] as for phylum Proteobacteria. Phylum 1. «Proteobacteria» Stackebrandt et al. 1986 (as class) ex 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] ier-Smith 2002 (as phylum) Subphylum 1. «Rhodobacteria» Cavalier-Smith 2002 (purple photosynthe
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] teria e.g. Caulobacter, Rhodospirillum, «Pelagibacter») Class 2. Chromatiia cl. n. Cavalier-Sm
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] scription as for Spirochaetae Phylum 1. «Spirochaetae» Cavalier-Smith 2002 (the classes were p
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] rphyl. n. Cavalier-Smith 2019 Phylum 1. «Planctobacteria» Cavalier-Smith 1987 em. (see Table 3 fo
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] ces, Chlamydia; 3 infraphyla) Phylum 2. «Sphingobacteria» Cavalier-Smith 1987 Subphylum 1. Gemmat
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] matimonas, Longimicrobium) Subphylum 2. «Calditrichae»** subphyl. n. Cavalier-Smith. Sole clas
