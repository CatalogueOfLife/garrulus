# pipeline-ceiling-nognf on curated / dev (mode A, match STRICT)

Date: 2026-12-01

Documents: 29

Finder: pipeline 0.1.0-SNAPSHOT, config `1224131292d79ac8ef080c2b7c21f3cd9a4d6ac143805ba5eacf884da4e05ef9`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 198 | 250 | 7 | 0.442 | 0.966 | 0.606 |
| &nbsp;&nbsp;block:ABSTRACT | 53 | 69 | 2 | 0.434 | 0.964 | 0.599 |
| &nbsp;&nbsp;block:CAPTION | 31 | 26 | 0 | 0.544 | 1.000 | 0.705 |
| &nbsp;&nbsp;block:HEADING | 8 | 4 | 1 | 0.667 | 0.889 | 0.762 |
| &nbsp;&nbsp;block:PARAGRAPH | 96 | 144 | 1 | 0.400 | 0.990 | 0.570 |
| &nbsp;&nbsp;block:TABLE_CELL | 2 | 2 | 0 | 0.500 | 1.000 | 0.667 |
| &nbsp;&nbsp;block:TITLE | 8 | 5 | 3 | 0.615 | 0.727 | 0.667 |
| &nbsp;&nbsp;kind:ABBREVIATED | 74 | 1 | 1 | 0.987 | 0.987 | 0.987 |
| &nbsp;&nbsp;kind:BINOMIAL | 78 | 15 | 2 | 0.839 | 0.975 | 0.902 |
| &nbsp;&nbsp;kind:UNINOMIAL | 46 | 234 | 4 | 0.164 | 0.920 | 0.279 |
| &nbsp;&nbsp;lang:en | 139 | 183 | 7 | 0.432 | 0.952 | 0.594 |
| &nbsp;&nbsp;lang:es | 3 | 2 | 0 | 0.600 | 1.000 | 0.750 |
| &nbsp;&nbsp;lang:fr | 19 | 12 | 0 | 0.613 | 1.000 | 0.760 |
| &nbsp;&nbsp;lang:und | 37 | 53 | 0 | 0.411 | 1.000 | 0.583 |
| &nbsp;&nbsp;stratum:ACTS | 5 | 8 | 1 | 0.385 | 0.833 | 0.526 |
| &nbsp;&nbsp;stratum:BROAD_EN | 34 | 52 | 4 | 0.395 | 0.895 | 0.548 |
| &nbsp;&nbsp;stratum:NON_EN | 22 | 14 | 0 | 0.611 | 1.000 | 0.759 |
| &nbsp;&nbsp;stratum:PENSOFT | 137 | 176 | 2 | 0.438 | 0.986 | 0.606 |
| acts | 6 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| contexts | 2 | 8 | 0 | 0.200 | 1.000 | 0.333 |
| main subject | 4 | 14 | 5 | 0.222 | 0.444 | 0.296 |
| authorship | 15 | 6 | 9 | 0.714 | 0.625 | 0.667 |

Gold names inside a longer rejected candidate (absorbed): 0

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (30 of 250 recorded)

- `openalex:W4413229983` [UNINOMIAL] «This» study presents the first molecularly co
- `openalex:W4409207899` [UNINOMIAL]  sexual dimorphism in plumage patterns. «The» monophyletic clade ‘booted eagles’ gene
- `openalex:W7114795836` [UNINOMIAL] e economical than enzymatic hydrolysis. «The» study aimed to optimize the hydrolysis 
- `openalex:W4408161575` [UNINOMIAL] ks With Environmental DNA Metabarcoding «Data» in a Coastal Marine Food Web
- `openalex:W4414865928` [UNINOMIAL] us with only an ultrasound (US) report. «No» serology reports were furnished. He had
- `openalex:W4410837196` [UNINOMIAL] rticularly in endemic areas, notably in «Morocco». Despite its generally benign nature du
- `openalex:W4411735138` [UNINOMIAL] nfectious agents (IA) in a host system. «This» technology allows large batches of samp
- `openalex:W7117900258` [UNINOMIAL] ened immune response in infected birds. «The» field survey was conducted from Novembe
- `openalex:W4411326215` [UNINOMIAL] «The» main objective of the Project is Abstra
- `openalex:W4415684239` [UNINOMIAL] «The» study of vegetation net primary product
- `openalex:W4408298287` [BINOMIAL] «The opossum» has been recognized as an intermediate 
- `openalex:W7128759777` [UNINOMIAL] ficantly affect the response variables. «The» relatively high sediment mass observed 
- `openalex:W4406679611` [UNINOMIAL]  four eastern communal conservancies in «Namibia» using questionnaire surveys administere
- `openalex:W4417208930` [UNINOMIAL] Resumen Introducción: «La» parasitosis infantil persiste como un p
- `openalex:W7126047464` [UNINOMIAL] alis a été mis en évidence.. Résultats. «La» fréquence de l’infection à T. vaginalis
- `pensoft:zookeys.1260.128800` [UNINOMIAL]  Mogensen Wildlife Refuge, northwestern «Costa» Rica. The areas bordered by dashed line
- `pensoft:bdj.13.e144840` [UNINOMIAL] «The» obtained statistics data are presented 
- `pensoft:zookeys.1253.163155` [UNINOMIAL]  subgenera of Aprostocetus Girault from «China» (females)
- `pensoft:phytokeys.238.118031` [UNINOMIAL] Cytisus ruthenicus Fisch. ex «Otto» in Allg. Gartenzeit. 12: 347 (1844)
- `pensoft:bdj.12.e129087` [UNINOMIAL] Metarhizium puerense «Hong» Yu bis, J. M. Ma & Z.Q. Wang sp. nov.
- `pensoft:phytokeys.268.176758` [UNINOMIAL] «Scales» oval, 5.8–7.1 × 4.1–4.6 µm. A wide post
- `pensoft:zookeys.1243.152263` [UNINOMIAL] «The» collection sites of Ptychognathus dajie
- `pensoft:phytokeys.268.172546` [UNINOMIAL] Accession «No».
- `pensoft:phytokeys.274.184803` [UNINOMIAL]  native Selaginella species to Guizhou, «China» and their infrageneric assignments.
- `openalex:W4405013555` [UNINOMIAL] angensis, a new species of the subgenus «Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `openalex:W4413229983` [UNINOMIAL]  were recovered from three individuals. «The» morphological characteristics of these 
- `openalex:W4409207899` [UNINOMIAL]  to facilitate a systematic comparison. «There» was significant individual variation in
- `openalex:W7114795836` [UNINOMIAL] c potential of resulting hydrolysate. A «Box»–Behnken design under the Response Surfa
- `openalex:W4408161575` [UNINOMIAL] nt biotic interactions remains unclear. «Here», we tackle this challenge and compare s
- `openalex:W4414865928` [UNINOMIAL] o multivesicular bone and spinal cysts. «The» patient was managed with oral albendazo

## False negatives (7 of 7 recorded)

- `openalex:W7114795836` [ABBREVIATED] probiotic candidates L. acidophilus and «L. delbrueckii spp. bulgaricus», along with assessments of the prebioti
- `openalex:W4414865928` [UNINOMIAL] the WHO-IWGE (Informal Working Group on «Echinococcosis») CE1-CE3 hydatid cysts. Differentials i
- `openalex:W4408298287` [UNINOMIAL] ANTIBODIES TO «BESNOITIA» SPP. IN THREE SPECIES OF FREERANGING OP
- `pensoft:zookeys.1260.128800` [UNINOMIAL] Order «Didelphimorpha» Gill, 1872
- `pensoft:zookeys.1243.152263` [BINOMIAL] ng, Dasi; 16 Aug. 2016; NCHUZOOL 16034. «Ptychognathus lipkei »NK Ng, 2010: Philippines • 4 males (para
- `openalex:W4405013555` [BINOMIAL] ulex sarpangensis, a new species of the «subgenus Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `openalex:W4408298287` [UNINOMIAL] N THREE SPECIES OF FREERANGING OPOSSUM («DIDELPHIS» SPP.) IN FLORIDA, USA, AND BRAZIL
