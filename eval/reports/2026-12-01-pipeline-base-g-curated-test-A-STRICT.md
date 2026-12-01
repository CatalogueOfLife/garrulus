# pipeline-base-g on curated / test (mode A, match STRICT)

Date: 2026-12-01

Documents: 71

Finder: pipeline 0.1.0-SNAPSHOT, config `5af6db8ca514bbf0581f1e77a241a66cb2bca27f2c3b550bc6e7b1deba92297c`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 547 | 69 | 75 | 0.888 | 0.879 | 0.884 |
| &nbsp;&nbsp;block:ABSTRACT | 129 | 19 | 10 | 0.872 | 0.928 | 0.899 |
| &nbsp;&nbsp;block:CAPTION | 183 | 3 | 60 | 0.984 | 0.753 | 0.853 |
| &nbsp;&nbsp;block:HEADING | 21 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 184 | 26 | 4 | 0.876 | 0.979 | 0.925 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 21 | 21 | 1 | 0.500 | 0.955 | 0.656 |
| &nbsp;&nbsp;kind:ABBREVIATED | 154 | 0 | 3 | 1.000 | 0.981 | 0.990 |
| &nbsp;&nbsp;kind:BINOMIAL | 168 | 6 | 2 | 0.966 | 0.988 | 0.977 |
| &nbsp;&nbsp;kind:TRINOMIAL | 6 | 0 | 3 | 1.000 | 0.667 | 0.800 |
| &nbsp;&nbsp;kind:UNINOMIAL | 219 | 63 | 67 | 0.777 | 0.766 | 0.771 |
| &nbsp;&nbsp;lang:en | 472 | 45 | 71 | 0.913 | 0.869 | 0.891 |
| &nbsp;&nbsp;lang:es | 17 | 7 | 4 | 0.708 | 0.810 | 0.756 |
| &nbsp;&nbsp;lang:fr | 4 | 2 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:pt | 14 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 40 | 15 | 0 | 0.727 | 1.000 | 0.842 |
| &nbsp;&nbsp;stratum:ACTS | 212 | 37 | 71 | 0.851 | 0.749 | 0.797 |
| &nbsp;&nbsp;stratum:BROAD_EN | 44 | 5 | 1 | 0.898 | 0.978 | 0.936 |
| &nbsp;&nbsp;stratum:NON_EN | 20 | 4 | 1 | 0.833 | 0.952 | 0.889 |
| &nbsp;&nbsp;stratum:PENSOFT | 271 | 23 | 2 | 0.922 | 0.993 | 0.956 |
| acts | 46 | 3 | 40 | 0.939 | 0.535 | 0.681 |
| contexts | 15 | 21 | 17 | 0.417 | 0.469 | 0.441 |
| main subject | 6 | 80 | 5 | 0.070 | 0.545 | 0.124 |
| authorship | 59 | 15 | 67 | 0.797 | 0.468 | 0.590 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (30 of 69 recorded)

- `openalex:W4410991980` [UNINOMIAL] sa ferganaensis Sheraliev & Peng, 2021 («Teleostei»: Nemacheilidae)
- `openalex:W4414511084` [UNINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda», Brachyura, Pilumnidae) based on molecu
- `openalex:W4413210974` [BINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera» × Elaeis guineensis (O×G), presentan va
- `openalex:W4416959617` [UNINOMIAL] lax dendrophila Belle, 1984, en Guyane («Odonata» : Libellulidae)
- `pensoft:bdj.13.e146229` [UNINOMIAL] observed on a leaf of Pueraria montana («Fabaceae») growing on a sunny, grassy hill (Fig. 
- `pensoft:bdj.14.e190624` [UNINOMIAL] ientificName: Cervaphis quercus; class: «Insecta»; order: Hemiptera; family: Aphididae; g
- `pensoft:phytokeys.271.181141` [UNINOMIAL] oquia Río Verde, Bosque Protector Cerro «Candelaria» (Fundación EcoMinga), upper Pastaza wat
- `pensoft:mycokeys.130.183564` [UNINOMIAL]  lives on dead twigs of Thalictrum sp. («Ranunculaceae»), 25 September 2025, Achala Rathnayaka,
- `pensoft:bdj.12.e123575` [UNINOMIAL] gates atratulus (Schenck, 1852); order: «Hymenoptera»; family: Formicidae; taxonRank: species
- `pensoft:mycokeys.110.136844` [UNINOMIAL] ard the substrate, sulcate or glabrous. «Ostiolum» periphysate. Ascomatal wall leathery to
- `pensoft:phytokeys.248.123248` [UNINOMIAL] Ecuador. Imbabura: Ibarra. Parroquia: «Lita». Unpaved road heading south, near Rocaf
- `pensoft:zookeys.1274.141366` [UNINOMIAL] e World (MEOW), and size range of world «Syrrhoe» species.
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] 5. Nitrospinia** cl. n. Cavalier-Smith («Nitrospinaceae»: Nitrospina) Subphylum 2. Acidobacteria
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  DNA-barcodes of species of C. subgenus «Telamonia» in the public sequence databases. This 
- `openalex:W4394689792` [UNINOMIAL] Gyrosigma dongtingense sp. nov. («Bacillariophyta») from Dongting Lake, China
- `openalex:W4403772617` [UNINOMIAL] ter, 1838, and Dictyocotes Kéler, 1940 («Phthiraptera»: Ischnocera), with descriptions of four
- `openalex:W4403399836` [UNINOMIAL] f the genus Schizotetranychus Trägårdh («Prostigmata»: Tetranychidae) from Saudi Arabia with 
- `openalex:W4405773338` [UNINOMIAL] Revision of the genus Amicula («Mollusca»: Polyplacophora: Mopaliidae)
- `openalex:W4403485334` [UNINOMIAL] Columnea conopurpurea («Gesneriaceae»), a New Pendulous Epiphytic Species fro
- `openalex:W4392694265` [UNINOMIAL] ee new species of Protoancylodiscoides («Monogenea»: Dactylogyridae) and biogeography of th
- `openalex:W4415449747` [UNINOMIAL] Cinco especies nuevas de Aniba («Lauraceae») de Colombia
- `openalex:W4410991980` [UNINOMIAL] nsis Sheraliev & Peng, 2021 (Teleostei: «Nemacheilidae»)
- `openalex:W4414511084` [UNINOMIAL] ives of Pilumnus Leach, 1816 (Decapoda, «Brachyura», Pilumnidae) based on molecular markers
- `openalex:W4413210974` [BINOMIAL] s interespecíficos de Elaeis oleifera × «Elaeis guineensis» (O×G), presentan variabilidad genética 
- `openalex:W4416959617` [UNINOMIAL] phila Belle, 1984, en Guyane (Odonata : «Libellulidae»)
- `pensoft:bdj.14.e190624` [UNINOMIAL] rvaphis quercus; class: Insecta; order: «Hemiptera»; family: Aphididae; genus: Cervaphis; t
- `pensoft:phytokeys.271.181141` [UNINOMIAL] eline above canyon, trail between Cerro «Candelaria» permanent plot #1 (2200 m) and high cam
- `pensoft:bdj.12.e123575` [UNINOMIAL] nck, 1852); order: Hymenoptera; family: «Formicidae»; taxonRank: species; Location: island: 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  cl. n. Cavalier-Smith (Nitrospinaceae: «Nitrospina») Subphylum 2. Acidobacteria** Cavalier-
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] en in difficult groups like C. subgenus «Telamonia», can be solved and consequently identif

## False negatives (30 of 75 recorded)

- `openalex:W4414511084` [TRINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda, Brachyura, Pilumnidae») based on molecular markers, with comme
- `openalex:W4413210974` [TRINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera × Elaeis guineensis» (O×G), presentan variabilidad genética 
- `pensoft:zookeys.1280.182768` [UNINOMIAL] stan, and (iii) the western and central «Himalaya» of Nepal. Notably, the Himalayan clades
- `pensoft:mycokeys.124.171541` [TRINOMIAL] Bayesian inference analysis of «Entoloma subg. Cubospora» based on ITS, LSU, rpb2, and tef1 seque
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] g. Rubrobacter, Conexibacter) Phylum 2. «Endobacteria» Cavalier-Smith 1998 as subphylum stat. 
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `openalex:W4394689792` [BINOMIAL] ma dongtingense sp. nov. belongs to the «section Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] diderm classes D; monoderms M) Class 1. «Halanaerobiia» cl. n. Cavalier-Smith (e.g. Halanaerobi
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED]  of reliable DNA-barcodes of species of «C. subgenus Telamonia» in the public sequence databases. This 
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lostridiia+ cl. n. Cavalier-Smith (e.g. «Clostridium», Heliobacterium, Sulfobacillus) M Class
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] problems, even in difficult groups like «C. subgenus Telamonia», can be solved and consequently identif
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] illidae* subcl. n. Cavalier-Smith (e.g. «Bacillus», Lactobacilllus) M Subclass 2. Erysipel
- `doi:10.1007/s13225-020-00459-1` [BINOMIAL] bly of barcoded species of Cortinarius, «subgen. Telamonia» in the public sequence databases. Also 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] yl. n. Cavalier-Smith 2019 Subphylum 1. «Synergistetes»** subphyl. n. Cavalier-Smith. Sole clas
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] % of all the currently known species of «C. subgenus Telamonia». In recent years they have also include
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] ion: eubacteria more clsoely related to «Thermus» than to Deinococcus. Type and sole orde
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] osta 2002. (e.g. Meiothermus) Phylum 3. «Fusobacteria» Garrity and Holt 2012. Sole class Fusob
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] mith 2019 (sister group to infrakingdom «Gracilicutes») Class 1. Aquificia** cl. n. Cavalier-S
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] .g. Thermodesulfatator) Infrakingdom 2. «Gracilicutes»* Cavalier-Smith 2006 Parvkingdom 1. Pro
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] tes* Cavalier-Smith 2006 Parvkingdom 1. «Proteobacteria» parvk. n. Cavalier-Smith. Description a
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] as for phylum Proteobacteria. Phylum 1. «Proteobacteria» Stackebrandt et al. 1986 (as class) ex 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] ier-Smith 2002 (as phylum) Subphylum 1. «Rhodobacteria» Cavalier-Smith 2002 (purple photosynthe
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] teria e.g. Caulobacter, Rhodospirillum, «Pelagibacter») Class 2. Chromatiia cl. n. Cavalier-Sm
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] dithiobacillidae (γ-proteobacteria e.g. «Chromatium», Acidithiobacillus, Escherichia) Subcla
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] yl n. Cavalier-Smith description as for «Spirochaetae» Phylum 1. Spirochaetae Cavalier-Smith 2
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] scription as for Spirochaetae Phylum 1. «Spirochaetae» Cavalier-Smith 2002 (the classes were p
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] l. n. Cavalier-Smith (e.g. Spirochaeta, «Treponema») Class 2. Leptospiria cl. n. Cavalier-S
