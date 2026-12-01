# pipeline-base-final on curated / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 71

Finder: pipeline 0.1.0-SNAPSHOT, config `5faa28c247cc5313410c1978a2add17a83b924c9ddfec44360171ba8b67bd512`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 562 | 72 | 60 | 0.886 | 0.904 | 0.895 |
| &nbsp;&nbsp;block:ABSTRACT | 129 | 19 | 10 | 0.872 | 0.928 | 0.899 |
| &nbsp;&nbsp;block:CAPTION | 199 | 3 | 44 | 0.985 | 0.819 | 0.894 |
| &nbsp;&nbsp;block:HEADING | 21 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 183 | 29 | 5 | 0.863 | 0.973 | 0.915 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 21 | 21 | 1 | 0.500 | 0.955 | 0.656 |
| &nbsp;&nbsp;kind:ABBREVIATED | 154 | 0 | 3 | 1.000 | 0.981 | 0.990 |
| &nbsp;&nbsp;kind:BINOMIAL | 168 | 11 | 2 | 0.939 | 0.988 | 0.963 |
| &nbsp;&nbsp;kind:TRINOMIAL | 7 | 0 | 2 | 1.000 | 0.778 | 0.875 |
| &nbsp;&nbsp;kind:UNINOMIAL | 233 | 61 | 53 | 0.793 | 0.815 | 0.803 |
| &nbsp;&nbsp;lang:en | 487 | 46 | 56 | 0.914 | 0.897 | 0.905 |
| &nbsp;&nbsp;lang:es | 17 | 9 | 4 | 0.654 | 0.810 | 0.723 |
| &nbsp;&nbsp;lang:fr | 4 | 2 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:pt | 14 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 40 | 15 | 0 | 0.727 | 1.000 | 0.842 |
| &nbsp;&nbsp;stratum:ACTS | 227 | 33 | 56 | 0.873 | 0.802 | 0.836 |
| &nbsp;&nbsp;stratum:BROAD_EN | 44 | 6 | 1 | 0.880 | 0.978 | 0.926 |
| &nbsp;&nbsp;stratum:NON_EN | 20 | 5 | 1 | 0.800 | 0.952 | 0.870 |
| &nbsp;&nbsp;stratum:PENSOFT | 271 | 28 | 2 | 0.906 | 0.993 | 0.948 |
| acts | 47 | 3 | 39 | 0.940 | 0.547 | 0.691 |
| contexts | 15 | 21 | 17 | 0.417 | 0.469 | 0.441 |
| main subject | 6 | 81 | 5 | 0.069 | 0.545 | 0.122 |
| authorship | 58 | 15 | 73 | 0.795 | 0.443 | 0.569 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (30 of 72 recorded)

- `openalex:W4410859805` [UNINOMIAL] bundant at inshore sites throughout the «Pilbara» and Kimberley, and even offshore to Ash
- `openalex:W4410991980` [UNINOMIAL] sa ferganaensis Sheraliev & Peng, 2021 («Teleostei»: Nemacheilidae)
- `openalex:W4414511084` [UNINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda», Brachyura, Pilumnidae) based on molecu
- `openalex:W4413210974` [BINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera» × Elaeis guineensis (O×G), presentan va
- `openalex:W4416959617` [UNINOMIAL] lax dendrophila Belle, 1984, en Guyane («Odonata» : Libellulidae)
- `pensoft:zookeys.1285.182943` [BINOMIAL] gular postero-medial projection, and 3) «U-shaped gnathos». Among the South American Gnorimoschemi
- `pensoft:bdj.13.e146229` [UNINOMIAL] observed on a leaf of Pueraria montana («Fabaceae») growing on a sunny, grassy hill (Fig. 
- `pensoft:bdj.14.e190624` [UNINOMIAL] ientificName: Cervaphis quercus; class: «Insecta»; order: Hemiptera; family: Aphididae; g
- `pensoft:zookeys.1280.182768` [UNINOMIAL]  s.s. and the Nepalese lineage) and the «Hazara» lineage show deeper within-lineage subs
- `pensoft:phytokeys.271.181141` [BINOMIAL]  is currently only known from the Cerro «Candelaria reserve» near Río Verde in Bosque Protector Cerr
- `pensoft:mycokeys.130.183564` [UNINOMIAL] he septum, rough-walled. Asexual morph: «Saprobic» on the dead twigs of Thalictrum sp. Coe
- `pensoft:bdj.12.e123575` [UNINOMIAL] gates atratulus (Schenck, 1852); order: «Hymenoptera»; family: Formicidae; taxonRank: species
- `pensoft:mycokeys.110.136844` [UNINOMIAL] ard the substrate, sulcate or glabrous. «Ostiolum» periphysate. Ascomatal wall leathery to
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
- `pensoft:zookeys.1285.182943` [BINOMIAL] the South American Gnorimoschemini, the «U-shaped gnathos» of Azaptilia resembles that of members 
- `pensoft:bdj.14.e190624` [UNINOMIAL] rvaphis quercus; class: Insecta; order: «Hemiptera»; family: Aphididae; genus: Cervaphis; t
- `pensoft:zookeys.1280.182768` [UNINOMIAL] In the concatenated ML analysis, the «Hazara» lineage was recovered as the earliest-d

## False negatives (30 of 60 recorded)

- `openalex:W4414511084` [TRINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda, Brachyura, Pilumnidae») based on molecular markers, with comme
- `openalex:W4413210974` [TRINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera × Elaeis guineensis» (O×G), presentan variabilidad genética 
- `pensoft:zookeys.1280.182768` [UNINOMIAL] stan, and (iii) the western and central «Himalaya» of Nepal. Notably, the Himalayan clades
- `pensoft:phytokeys.274.183749` [UNINOMIAL] is found in association with species of «Acer» L., Pinus L., and Miscanthus Andersson.
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] g. Rubrobacter, Conexibacter) Phylum 2. «Endobacteria» Cavalier-Smith 1998 as subphylum stat. 
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `openalex:W4394689792` [BINOMIAL] ma dongtingense sp. nov. belongs to the «section Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] diderm classes D; monoderms M) Class 1. «Halanaerobiia» cl. n. Cavalier-Smith (e.g. Halanaerobi
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED]  of reliable DNA-barcodes of species of «C. subgenus Telamonia» in the public sequence databases. This 
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] yl. n. Cavalier-Smith 2019 Subphylum 1. «Synergistetes»** subphyl. n. Cavalier-Smith. Sole clas
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] problems, even in difficult groups like «C. subgenus Telamonia», can be solved and consequently identif
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] .g. Thermodesulfatator) Infrakingdom 2. «Gracilicutes»* Cavalier-Smith 2006 Parvkingdom 1. Pro
- `doi:10.1007/s13225-020-00459-1` [BINOMIAL] bly of barcoded species of Cortinarius, «subgen. Telamonia» in the public sequence databases. Also 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] gy from included groups. Superphylum 1. «Spirochaetes» superphyl n. Cavalier-Smith description
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] % of all the currently known species of «C. subgenus Telamonia». In recent years they have also include
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] matimonas, Longimicrobium) Subphylum 2. «Calditrichae»** subphyl. n. Cavalier-Smith. Sole clas
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] er-Smith (e.g. Caldithrix) Subphylum 3. «Chlorobia» subphyl. n. Cavalier-Smith Infraphylum 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] bphyl. n. Cavalier-Smith Infraphylum 1. «Chlorobi»** infraphyl. n. Cavalier-Smith Class 1.
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] erium, Melioribacterium) Infraphylum 2. «Bacteroidetes» ** infraphyl. n. Cavalier-Smith Supercl
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] Bacillus, Lactobacilllus) M Subclass 2. «Erysipelotrichiidae» subcl. n. Cavalier-Smith (e.g. Turiciba
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] hur bacteria and relatives) Subclass 1. «Acidithiobacillidae» (γ-proteobacteria e.g. Chromatium, Acid
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] ithiobacillus, Escherichia) Subclass 2. «Neisseriidae» Cavalier-Smith subcl. n. (β-proteobacte
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] er-Smith (δ-proteobacteria) Subclass 1. «Mycococcidae» subcl. n. Cavalier-Smith (e.g. Myxococc
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] er-Smith (e.g. Myxococcus,) Subclass 2. «Geobacteridae» subcl. n. Cavalier-Smith (e.g. Geobacte
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lier-Smith (e.g. Geobacter) Subclass 3. «Oligoflexidae» (Bdellovibrio, Oligoflexus) Class 5. Ni
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] eobacteria, and reveal robust new phyla «Synthermota» and Aquithermota. Monoderm Posibacteria
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] reveal robust new phyla Synthermota and «Aquithermota». Monoderm Posibacteria and Mollicutes (
