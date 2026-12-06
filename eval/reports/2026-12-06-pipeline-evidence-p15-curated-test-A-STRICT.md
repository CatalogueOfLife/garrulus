# pipeline-evidence-p15 on curated / test (mode A, match STRICT)

Date: 2026-12-06

Documents: 80

Finder: pipeline 0.1.0-SNAPSHOT, config `6d4d4dc83b7fd187df37fcf3d21693aabafd95ec5db7505eb45b70a30fcfde01`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 612 | 21 | 88 | 0.967 | 0.874 | 0.918 |
| &nbsp;&nbsp;block:ABSTRACT | 149 | 9 | 24 | 0.943 | 0.861 | 0.900 |
| &nbsp;&nbsp;block:CAPTION | 192 | 0 | 55 | 1.000 | 0.777 | 0.875 |
| &nbsp;&nbsp;block:HEADING | 20 | 0 | 1 | 1.000 | 0.952 | 0.976 |
| &nbsp;&nbsp;block:PARAGRAPH | 197 | 11 | 6 | 0.947 | 0.970 | 0.959 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 45 | 1 | 2 | 0.978 | 0.957 | 0.968 |
| &nbsp;&nbsp;kind:ABBREVIATED | 164 | 0 | 2 | 1.000 | 0.988 | 0.994 |
| &nbsp;&nbsp;kind:BINOMIAL | 178 | 5 | 1 | 0.973 | 0.994 | 0.983 |
| &nbsp;&nbsp;kind:TRINOMIAL | 7 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;kind:UNINOMIAL | 263 | 16 | 85 | 0.943 | 0.756 | 0.839 |
| &nbsp;&nbsp;lang:de | 2 | 1 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:en | 514 | 12 | 83 | 0.977 | 0.861 | 0.915 |
| &nbsp;&nbsp;lang:es | 20 | 7 | 3 | 0.741 | 0.870 | 0.800 |
| &nbsp;&nbsp;lang:fr | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:pt | 14 | 1 | 0 | 0.933 | 1.000 | 0.966 |
| &nbsp;&nbsp;lang:und | 53 | 0 | 2 | 1.000 | 0.964 | 0.981 |
| &nbsp;&nbsp;stratum:ACTS | 241 | 5 | 78 | 0.980 | 0.755 | 0.853 |
| &nbsp;&nbsp;stratum:BROAD_EN | 56 | 1 | 6 | 0.982 | 0.903 | 0.941 |
| &nbsp;&nbsp;stratum:NON_EN | 29 | 4 | 0 | 0.879 | 1.000 | 0.935 |
| &nbsp;&nbsp;stratum:PENSOFT | 286 | 11 | 4 | 0.963 | 0.986 | 0.974 |
| acts | 51 | 2 | 39 | 0.962 | 0.567 | 0.713 |
| contexts | 15 | 20 | 18 | 0.429 | 0.455 | 0.441 |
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
- `openalex:W7216840899` [UNINOMIAL] una e Persistência de Atropelamentos na «Rodovia» SP-320 (SP)
- `openalex:W4412748780` [UNINOMIAL] nsformations occurring in south-central «Amazonia», where native evergreen forests are bei
- `pensoft:zookeys.1280.182768` [UNINOMIAL]  s.s. and the Nepalese lineage) and the «Hazara» lineage show deeper within-lineage subs
- `pensoft:mycokeys.130.183564` [UNINOMIAL] d twigs of Thalictrum sp. Sexual morph: «Ascomata» 190–250 μm high × 190–225 μm diam. (x̄ 
- `pensoft:mycokeys.110.136844` [BINOMIAL]  (Partially adopted from Réblová 2006.) «Asexual morph». Hyphomycetous, dematiaceous; in cultur
- `pensoft:zookeys.1223.137184` [UNINOMIAL]  Aug. 2024; Shuo Liu leg.; KIZ 2024083. «Paratype». China • ♀; same locality; 24 Aug. 2024
- `pensoft:mycokeys.124.171541` [BINOMIAL] 11–22 μm, clavate, 4-spored, colorless. «Lamellar edge» heterogeneous. Cheilocystidia 28–89 × 7
- `openalex:W4415449747` [UNINOMIAL] nta mayor diversidad en la región de la «Amazonia» y Guayanas. Su circunscripción morfológ
- `openalex:W4413210974` [UNINOMIAL]  de O×G (Coari × La Me (C×LM), Manaos × «Compacta» (M×C) y Brasil × Djongo (B×DJ)) fueron 
- `pensoft:zookeys.1280.182768` [UNINOMIAL] In the concatenated ML analysis, the «Hazara» lineage was recovered as the earliest-d
- `pensoft:mycokeys.130.183564` [UNINOMIAL] itary and scattered, black, unilocular. «Peridium» 20–35 μm wide, composed of two layers, 
- `pensoft:mycokeys.124.171541` [BINOMIAL] nt, thin-walled. Pleurocystidia absent. «Lamellar trama» regular, made up of cylindrical hyphae 
- `openalex:W4415449747` [BINOMIAL] ecímenes para el tratamiento del género «Aniba para» Colombia, se han identificado algunos e
- `pensoft:zookeys.1280.182768` [UNINOMIAL] relationship between the Hindu Kush and «Hazara» lineages, but the overall topology of t
- `pensoft:mycokeys.130.183564` [UNINOMIAL] he septum, rough-walled. Asexual morph: «Saprobic» on the dead twigs of Thalictrum sp. Coe
- `openalex:W4415449747` [BINOMIAL] ustran cinco nuevas especies del género «Aniba para» Colombia pertenecientes al grupo “affin
- `pensoft:zookeys.1280.182768` [UNINOMIAL] relationship between the Hindu Kush and «Hazara» lineages was low. The mitochondrial-onl
- `openalex:W4415449747` [UNINOMIAL] nsis sp. nov. crecen en los Andes de la «Cordillera» Oriental, A. anuliglandulosa y A. carde
- `openalex:W4415449747` [UNINOMIAL] anuliglandulosa y A. cardenasiana en la «Amazonia», y A. giraldo-canasii sp. nov. únicamen

## False negatives (30 of 88 recorded)

- `openalex:W4413245474` [UNINOMIAL] he results revealed that the mixture of «Sargassum» contained all the ten EAA, although it 
- `openalex:W4414511084` [UNINOMIAL] «Pilumnus» is a highly speciose brachyuran crab ge
- `openalex:W4408296502` [BINOMIAL]  such planning for the European bison ( «Bison bonasus» ), Europe's largest land mammal current
- `pensoft:zookeys.1285.182943` [UNINOMIAL] «Azaptilia» Vargas gen. nov.
- `pensoft:bdj.14.e190624` [UNINOMIAL] rvaphis quercus; class: Insecta; order: «Hemiptera»; family: Aphididae; genus: Cervaphis; t
- `pensoft:mycokeys.130.183564` [UNINOMIAL] The epithet refers to the host genus “«Swietenia»”, from which the fungus was collected.
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] phyly, that many 'rDNA-phyla' belong in «Proteobacteria», and reveal robust new phyla Synthermot
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED]  of reliable DNA-barcodes of species of «C. subgenus Telamonia» in the public sequence databases. This 
- `openalex:W4394689792` [UNINOMIAL] Gyrosigma dongtingense sp. nov. («Bacillariophyta») from Dongting Lake, China
- `openalex:W4391116097` [UNINOMIAL] species complexes of Western Australian «Isopogon» (Proteaceae) using RADseq
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `openalex:W4413245474` [UNINOMIAL] usions and Application of results : The «Sargassum» mixture, from the coast of Benin, displ
- `pensoft:bdj.14.e190624` [UNINOMIAL] siphum pasaniae; class: Insecta; order: «Hemiptera»; family: Aphididae; genus: Eutrichosiph
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] eobacteria, and reveal robust new phyla «Synthermota» and Aquithermota. Monoderm Posibacteria
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] arcoded species of Cortinarius, subgen. «Telamonia» in the public sequence databases. Also 
- `openalex:W4394689792` [UNINOMIAL] ingense sp. nov. belongs to the section «Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `openalex:W4413245474` [UNINOMIAL] ing fish feeding costs. The quantity of «Sargassum» required to make the fish feed will dep
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] reveal robust new phyla Synthermota and «Aquithermota». Monoderm Posibacteria and Mollicutes (
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `openalex:W4413245474` [UNINOMIAL] nt in protein and especially the EAA of «Sargassum», the possibility to replace the common 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  Synthermota and Aquithermota. Monoderm «Posibacteria» and Mollicutes (two separate wall losse
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] % of all the currently known species of «C. subgenus Telamonia». In recent years they have also include
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] etic: multiple outer membrane losses in «Endobacteria» occurred separately from Actinobacteria
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  being their sisters and rooted between «Filarchaeota» (=Proteoarchaeota, including 'Asgardia'
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] sters and rooted between Filarchaeota (=«Proteoarchaeota», including 'Asgardia') and Euryarchaeot
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] archaeota (=Proteoarchaeota, including '«Asgardia»') and Euryarchaeota sensu-lato (includi
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] teoarchaeota, including 'Asgardia') and «Euryarchaeota» sensu-lato (including ultrasimplified '
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] wo-domain trees group eukaryotes within «Planctobacteria», and archaebacteria with Planctobacteri
