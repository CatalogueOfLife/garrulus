# pipeline-ceiling on curated / dev (mode A, match STRICT)

Date: 2026-12-01

Documents: 29

Finder: pipeline 0.1.0-SNAPSHOT, config `053e82fb16fc31f0dc614ed819c2325e6aaa80ab3fe05657f601b8126dbb06bd`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 200 | 343 | 5 | 0.368 | 0.976 | 0.535 |
| &nbsp;&nbsp;block:ABSTRACT | 53 | 100 | 2 | 0.346 | 0.964 | 0.510 |
| &nbsp;&nbsp;block:CAPTION | 31 | 36 | 0 | 0.463 | 1.000 | 0.633 |
| &nbsp;&nbsp;block:HEADING | 8 | 4 | 1 | 0.667 | 0.889 | 0.762 |
| &nbsp;&nbsp;block:PARAGRAPH | 96 | 185 | 1 | 0.342 | 0.990 | 0.508 |
| &nbsp;&nbsp;block:TABLE_CELL | 2 | 3 | 0 | 0.400 | 1.000 | 0.571 |
| &nbsp;&nbsp;block:TITLE | 10 | 15 | 1 | 0.400 | 0.909 | 0.556 |
| &nbsp;&nbsp;kind:ABBREVIATED | 74 | 1 | 1 | 0.987 | 0.987 | 0.987 |
| &nbsp;&nbsp;kind:BINOMIAL | 78 | 15 | 2 | 0.839 | 0.975 | 0.902 |
| &nbsp;&nbsp;kind:UNINOMIAL | 48 | 327 | 2 | 0.128 | 0.960 | 0.226 |
| &nbsp;&nbsp;lang:de | 0 | 3 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;lang:en | 141 | 262 | 5 | 0.350 | 0.966 | 0.514 |
| &nbsp;&nbsp;lang:es | 3 | 2 | 0 | 0.600 | 1.000 | 0.750 |
| &nbsp;&nbsp;lang:fr | 19 | 15 | 0 | 0.559 | 1.000 | 0.717 |
| &nbsp;&nbsp;lang:und | 37 | 61 | 0 | 0.378 | 1.000 | 0.548 |
| &nbsp;&nbsp;stratum:ACTS | 5 | 9 | 1 | 0.357 | 0.833 | 0.500 |
| &nbsp;&nbsp;stratum:BROAD_EN | 36 | 86 | 2 | 0.295 | 0.947 | 0.450 |
| &nbsp;&nbsp;stratum:NON_EN | 22 | 20 | 0 | 0.524 | 1.000 | 0.688 |
| &nbsp;&nbsp;stratum:PENSOFT | 137 | 228 | 2 | 0.375 | 0.986 | 0.544 |
| acts | 6 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| contexts | 2 | 8 | 0 | 0.200 | 1.000 | 0.333 |
| main subject | 4 | 26 | 5 | 0.133 | 0.444 | 0.205 |
| authorship | 15 | 6 | 9 | 0.714 | 0.625 | 0.667 |

Gold names inside a longer rejected candidate (absorbed): 0

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (30 of 343 recorded)

- `openalex:W4413229983` [UNINOMIAL] «This» study presents the first molecularly co
- `openalex:W4409207899` [UNINOMIAL]  sexual dimorphism in plumage patterns. «The» monophyletic clade ‘booted eagles’ gene
- `openalex:W7114795836` [UNINOMIAL] e economical than enzymatic hydrolysis. «The» study aimed to optimize the hydrolysis 
- `openalex:W4408161575` [UNINOMIAL] ks With Environmental DNA Metabarcoding «Data» in a Coastal Marine Food Web
- `openalex:W4414865928` [UNINOMIAL] us with only an ultrasound (US) report. «No» serology reports were furnished. He had
- `openalex:W4410837196` [UNINOMIAL] «Vertebral» and Spinal Cord Hydatidosis: A Case Ser
- `openalex:W4411735138` [UNINOMIAL] n of a wide range of infectious agents («IA») in a host system. This technology allo
- `openalex:W7117900258` [UNINOMIAL] cidence of Columbicola columbae lice in «Domestic» pigeons and Laughing doves in Babylon g
- `openalex:W4411326215` [UNINOMIAL] «Wild» Animal Detection and Alert System
- `openalex:W4415684239` [UNINOMIAL] Spatiotemporal Dynamics and Drivers of «Vegetation» NPP in the Yanshan-Taihang Mountain Eco
- `openalex:W4408298287` [UNINOMIAL] IA SPP. IN THREE SPECIES OF FREERANGING «OPOSSUM» (DIDELPHIS SPP.) IN FLORIDA, USA, AND B
- `openalex:W7128759777` [UNINOMIAL] ficantly affect the response variables. «The» relatively high sediment mass observed 
- `openalex:W4409765352` [UNINOMIAL] Sudden «Death» With Lyme Disease Myocarditis: A Case R
- `openalex:W4406679611` [UNINOMIAL]  four eastern communal conservancies in «Namibia» using questionnaire surveys administere
- `openalex:W4417208930` [UNINOMIAL] Resumen Introducción: «La» parasitosis infantil persiste como un p
- `openalex:W7126047464` [UNINOMIAL] alis a été mis en évidence.. Résultats. «La» fréquence de l’infection à T. vaginalis
- `openalex:W7126510610` [UNINOMIAL] euen Studie die EU und ihre Fangquoten. «Die» Rede ist von systematischem Versagen in
- `pensoft:zookeys.1260.128800` [UNINOMIAL]  Mogensen Wildlife Refuge, northwestern «Costa» Rica. The areas bordered by dashed line
- `pensoft:bdj.13.e144840` [UNINOMIAL] «The» obtained statistics data are presented 
- `pensoft:zookeys.1253.163155` [UNINOMIAL]  subgenera of Aprostocetus Girault from «China» (females)
- `pensoft:phytokeys.238.118031` [UNINOMIAL] «Stems»
- `pensoft:bdj.12.e129087` [UNINOMIAL] Metarhizium puerense «Hong» Yu bis, J. M. Ma & Z.Q. Wang sp. nov.
- `pensoft:phytokeys.268.176758` [UNINOMIAL] «Scales» oval, 5.8–7.1 × 4.1–4.6 µm. A wide post
- `pensoft:zookeys.1243.152263` [UNINOMIAL] «The» collection sites of Ptychognathus dajie
- `pensoft:phytokeys.268.172546` [UNINOMIAL] Accession «No».
- `pensoft:phytokeys.274.184803` [UNINOMIAL]  native Selaginella species to Guizhou, «China» and their infrageneric assignments.
- `openalex:W4405013555` [UNINOMIAL] angensis, a new species of the subgenus «Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `openalex:W4413229983` [UNINOMIAL]  were recovered from three individuals. «The» morphological characteristics of these 
- `openalex:W4409207899` [UNINOMIAL] enerally do not, except for the Crowned «Eagle» Stephanoaetus coronatus, which are beli
- `openalex:W7114795836` [UNINOMIAL] c potential of resulting hydrolysate. A «Box»–Behnken design under the Response Surfa

## False negatives (5 of 5 recorded)

- `openalex:W7114795836` [ABBREVIATED] probiotic candidates L. acidophilus and «L. delbrueckii spp. bulgaricus», along with assessments of the prebioti
- `openalex:W4414865928` [UNINOMIAL] the WHO-IWGE (Informal Working Group on «Echinococcosis») CE1-CE3 hydatid cysts. Differentials i
- `pensoft:zookeys.1260.128800` [UNINOMIAL] Order «Didelphimorpha» Gill, 1872
- `pensoft:zookeys.1243.152263` [BINOMIAL] ng, Dasi; 16 Aug. 2016; NCHUZOOL 16034. «Ptychognathus lipkei »NK Ng, 2010: Philippines • 4 males (para
- `openalex:W4405013555` [BINOMIAL] ulex sarpangensis, a new species of the «subgenus Culiciomyia» Theobald of the genus Culex Linnaeus (D
