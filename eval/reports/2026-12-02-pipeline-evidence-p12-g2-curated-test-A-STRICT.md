# pipeline-evidence-p12-g2 on curated / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 80

Finder: pipeline 0.1.0-SNAPSHOT, config `009881e9fa56bbc0207cc6fbc8330deba17ed90542b2761440d64d5a6deeb849`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 612 | 21 | 87 | 0.967 | 0.876 | 0.919 |
| &nbsp;&nbsp;block:ABSTRACT | 152 | 8 | 21 | 0.950 | 0.879 | 0.913 |
| &nbsp;&nbsp;block:CAPTION | 189 | 0 | 57 | 1.000 | 0.768 | 0.869 |
| &nbsp;&nbsp;block:HEADING | 21 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 195 | 12 | 8 | 0.942 | 0.961 | 0.951 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 46 | 1 | 1 | 0.979 | 0.979 | 0.979 |
| &nbsp;&nbsp;kind:ABBREVIATED | 164 | 0 | 2 | 1.000 | 0.988 | 0.994 |
| &nbsp;&nbsp;kind:BINOMIAL | 178 | 0 | 1 | 1.000 | 0.994 | 0.997 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 1 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 7 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;kind:UNINOMIAL | 263 | 20 | 84 | 0.929 | 0.758 | 0.835 |
| &nbsp;&nbsp;lang:de | 2 | 1 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:en | 515 | 15 | 81 | 0.972 | 0.864 | 0.915 |
| &nbsp;&nbsp;lang:es | 20 | 5 | 3 | 0.800 | 0.870 | 0.833 |
| &nbsp;&nbsp;lang:fr | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:pt | 14 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 52 | 0 | 3 | 1.000 | 0.945 | 0.972 |
| &nbsp;&nbsp;stratum:ACTS | 240 | 5 | 79 | 0.980 | 0.752 | 0.851 |
| &nbsp;&nbsp;stratum:BROAD_EN | 59 | 1 | 3 | 0.983 | 0.952 | 0.967 |
| &nbsp;&nbsp;stratum:NON_EN | 29 | 3 | 0 | 0.906 | 1.000 | 0.951 |
| &nbsp;&nbsp;stratum:PENSOFT | 284 | 12 | 5 | 0.959 | 0.983 | 0.971 |
| acts | 50 | 2 | 40 | 0.962 | 0.556 | 0.704 |
| contexts | 15 | 21 | 18 | 0.417 | 0.455 | 0.435 |
| main subject | 7 | 87 | 5 | 0.074 | 0.583 | 0.132 |
| authorship | 59 | 15 | 65 | 0.797 | 0.476 | 0.596 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (21 of 21 recorded)

- `openalex:W4410859805` [UNINOMIAL] bundant at inshore sites throughout the «Pilbara» and Kimberley, and even offshore to Ash
- `openalex:W4413210974` [UNINOMIAL] distintos de O×G (Coari × La Me (C×LM), «Manaos» × Compacta (M×C) y Brasil × Djongo (B×D
- `openalex:W4412748780` [UNINOMIAL] nsformations occurring in south-central «Amazonia», where native evergreen forests are bei
- `pensoft:zookeys.1285.182943` [INFRAGENERIC] known from the arid environments of the «Atacama (Chile)» and Sechura (Peru) deserts.
- `pensoft:zookeys.1256.162903` [UNINOMIAL] on tube. Photographs were stacked using «Helicon» Focus B (HeliconSoft, Ukraine) and plat
- `pensoft:zookeys.1280.182768` [UNINOMIAL] stan, and (iii) the western and central «Himalaya» of Nepal. Notably, the Himalayan clades
- `pensoft:phytokeys.271.181141` [UNINOMIAL]  Candelaria (Fundación EcoMinga), upper «Pastaza» watershed, high ridgeline above canyon,
- `pensoft:mycokeys.130.183564` [UNINOMIAL] he septum, rough-walled. Asexual morph: «Saprobic» on the dead twigs of Thalictrum sp. Coe
- `openalex:W4403772617` [UNINOMIAL] urcatus sp. nov. ex Lophophorus lhuysii «Geoffroy» Saint-Hilaire, 1866; Goniocotes cacumen
- `openalex:W4403485334` [UNINOMIAL] urpurea (Gesneriaceae), a New Pendulous «Epiphytic» Species from the Colombian Massif in th
- `openalex:W4415449747` [UNINOMIAL] nta mayor diversidad en la región de la «Amazonia» y Guayanas. Su circunscripción morfológ
- `openalex:W4413210974` [UNINOMIAL]  de O×G (Coari × La Me (C×LM), Manaos × «Compacta» (M×C) y Brasil × Djongo (B×DJ)) fueron 
- `pensoft:zookeys.1280.182768` [UNINOMIAL]  s.s. and the Nepalese lineage) and the «Hazara» lineage show deeper within-lineage subs
- `pensoft:mycokeys.130.183564` [UNINOMIAL] 4 h. Germ tubes produced at one side of «Conidia». Colonies on PDA reaching 2–3.5 cm diam
- `openalex:W4415449747` [UNINOMIAL] nsis sp. nov. crecen en los Andes de la «Cordillera» Oriental, A. anuliglandulosa y A. carde
- `pensoft:zookeys.1280.182768` [UNINOMIAL] In the concatenated ML analysis, the «Hazara» lineage was recovered as the earliest-d
- `openalex:W4415449747` [UNINOMIAL] anuliglandulosa y A. cardenasiana en la «Amazonia», y A. giraldo-canasii sp. nov. únicamen
- `pensoft:zookeys.1280.182768` [UNINOMIAL] m the Chamba region in the northwestern «Himalaya» of India and, unexpectedly, by a specim
- `pensoft:zookeys.1280.182768` [UNINOMIAL] relationship between the Hindu Kush and «Hazara» lineages, but the overall topology of t
- `pensoft:zookeys.1280.182768` [UNINOMIAL] relationship between the Hindu Kush and «Hazara» lineages was low. The mitochondrial-onl
- `pensoft:zookeys.1280.182768` [UNINOMIAL] vered strong support for the Hindu Kush–«Hazara» sister relationship.

## False negatives (30 of 87 recorded)

- `openalex:W4413245474` [UNINOMIAL] usions and Application of results : The «Sargassum» mixture, from the coast of Benin, displ
- `openalex:W4414511084` [UNINOMIAL] «Pilumnus» is a highly speciose brachyuran crab ge
- `openalex:W4408296502` [BINOMIAL]  such planning for the European bison ( «Bison bonasus» ), Europe's largest land mammal current
- `pensoft:bdj.14.e190624` [UNINOMIAL] rvaphis quercus; class: Insecta; order: «Hemiptera»; family: Aphididae; genus: Cervaphis; t
- `pensoft:zookeys.1256.162903` [UNINOMIAL] to the checklist of the Indo-Australian «Glossamegilla» was compiled by examining the RMNH coll
- `pensoft:mycokeys.130.183564` [UNINOMIAL] The epithet refers to the host genus “«Swietenia»”, from which the fungus was collected.
- `pensoft:bdj.12.e123575` [UNINOMIAL] racletus cimiciformis von Heyden, 1837 («Hemiptera», Aphididae) were found. It is an aphid 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] phyly, that many 'rDNA-phyla' belong in «Proteobacteria», and reveal robust new phyla Synthermot
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED]  of reliable DNA-barcodes of species of «C. subgenus Telamonia» in the public sequence databases. This 
- `openalex:W4394689792` [UNINOMIAL] Gyrosigma dongtingense sp. nov. («Bacillariophyta») from Dongting Lake, China
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `pensoft:bdj.14.e190624` [UNINOMIAL] siphum pasaniae; class: Insecta; order: «Hemiptera»; family: Aphididae; genus: Eutrichosiph
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] eobacteria, and reveal robust new phyla «Synthermota» and Aquithermota. Monoderm Posibacteria
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] arcoded species of Cortinarius, subgen. «Telamonia» in the public sequence databases. Also 
- `openalex:W4394689792` [UNINOMIAL] ingense sp. nov. belongs to the section «Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] reveal robust new phyla Synthermota and «Aquithermota». Monoderm Posibacteria and Mollicutes (
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  Synthermota and Aquithermota. Monoderm «Posibacteria» and Mollicutes (two separate wall losse
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] % of all the currently known species of «C. subgenus Telamonia». In recent years they have also include
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] etic: multiple outer membrane losses in «Endobacteria» occurred separately from Actinobacteria
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  being their sisters and rooted between «Filarchaeota» (=Proteoarchaeota, including 'Asgardia'
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] sters and rooted between Filarchaeota (=«Proteoarchaeota», including 'Asgardia') and Euryarchaeot
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] archaeota (=Proteoarchaeota, including '«Asgardia»') and Euryarchaeota sensu-lato (includi
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] teoarchaeota, including 'Asgardia') and «Euryarchaeota» sensu-lato (including ultrasimplified '
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] wo-domain trees group eukaryotes within «Planctobacteria», and archaebacteria with Planctobacteri
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lanctobacteria, and archaebacteria with «Planctobacteria»/Sphingobacteria. Integrated molecular/p
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] and archaebacteria with Planctobacteria/«Sphingobacteria». Integrated molecular/palaeontological 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  of key pre-neomuran characters favours «Planctobacteria» only as ancestral to neomura, which app
