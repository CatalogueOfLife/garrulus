# pipeline-base-final2-gn on curated / test (mode A, match STRICT)

Date: 2026-12-04

Documents: 80

Finder: pipeline 0.1.0-SNAPSHOT, config `4b2f1b2aaa4bf9f3569f1f938b33fff967079643e8fac695348a5bc0b1adc01c`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 640 | 26 | 60 | 0.961 | 0.914 | 0.937 |
| &nbsp;&nbsp;block:ABSTRACT | 159 | 11 | 14 | 0.935 | 0.919 | 0.927 |
| &nbsp;&nbsp;block:CAPTION | 203 | 0 | 44 | 1.000 | 0.822 | 0.902 |
| &nbsp;&nbsp;block:HEADING | 21 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 201 | 15 | 2 | 0.931 | 0.990 | 0.959 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 47 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;kind:ABBREVIATED | 163 | 0 | 3 | 1.000 | 0.982 | 0.991 |
| &nbsp;&nbsp;kind:BINOMIAL | 178 | 9 | 1 | 0.952 | 0.994 | 0.973 |
| &nbsp;&nbsp;kind:TRINOMIAL | 7 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;kind:UNINOMIAL | 292 | 17 | 56 | 0.945 | 0.839 | 0.889 |
| &nbsp;&nbsp;lang:de | 2 | 1 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:en | 540 | 18 | 57 | 0.968 | 0.905 | 0.935 |
| &nbsp;&nbsp;lang:es | 20 | 7 | 3 | 0.741 | 0.870 | 0.800 |
| &nbsp;&nbsp;lang:fr | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:pt | 14 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 55 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:ACTS | 261 | 9 | 58 | 0.967 | 0.818 | 0.886 |
| &nbsp;&nbsp;stratum:BROAD_EN | 60 | 1 | 2 | 0.984 | 0.968 | 0.976 |
| &nbsp;&nbsp;stratum:NON_EN | 29 | 2 | 0 | 0.935 | 1.000 | 0.967 |
| &nbsp;&nbsp;stratum:PENSOFT | 290 | 14 | 0 | 0.954 | 1.000 | 0.976 |
| acts | 52 | 3 | 38 | 0.945 | 0.578 | 0.717 |
| contexts | 15 | 21 | 18 | 0.417 | 0.455 | 0.435 |
| main subject | 7 | 90 | 5 | 0.072 | 0.583 | 0.128 |
| authorship | 59 | 15 | 73 | 0.797 | 0.447 | 0.573 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (26 of 26 recorded)

- `openalex:W4410859805` [UNINOMIAL] bundant at inshore sites throughout the «Pilbara» and Kimberley, and even offshore to Ash
- `openalex:W4413210974` [BINOMIAL]  La investigación se realizó en la Zona «Suroccidental colombiana» durante las estaciones seca y lluviosa.
- `openalex:W4412748780` [UNINOMIAL] nsformations occurring in south-central «Amazonia», where native evergreen forests are bei
- `pensoft:zookeys.1285.182943` [BINOMIAL] gular postero-medial projection, and 3) «U-shaped gnathos». Among the South American Gnorimoschemi
- `pensoft:zookeys.1280.182768` [UNINOMIAL]  s.s. and the Nepalese lineage) and the «Hazara» lineage show deeper within-lineage subs
- `pensoft:phytokeys.271.181141` [UNINOMIAL] oquia Río Verde, Bosque Protector Cerro «Candelaria» (Fundación EcoMinga), upper Pastaza wat
- `pensoft:mycokeys.110.136844` [UNINOMIAL] ard the substrate, sulcate or glabrous. «Ostiolum» periphysate. Ascomatal wall leathery to
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  DNA-barcodes of species of C. subgenus «Telamonia» in the public sequence databases. This 
- `openalex:W4415449747` [BINOMIAL] Antecedentes y Objetivos: «Aniba es» un género de árboles y arbustos pertene
- `pensoft:zookeys.1285.182943` [BINOMIAL] the South American Gnorimoschemini, the «U-shaped gnathos» of Azaptilia resembles that of members 
- `pensoft:zookeys.1280.182768` [UNINOMIAL] In the concatenated ML analysis, the «Hazara» lineage was recovered as the earliest-d
- `pensoft:phytokeys.271.181141` [UNINOMIAL]  Candelaria (Fundación EcoMinga), upper «Pastaza» watershed, high ridgeline above canyon,
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] en in difficult groups like C. subgenus «Telamonia», can be solved and consequently identif
- `openalex:W4415449747` [UNINOMIAL] nta mayor diversidad en la región de la «Amazonia» y Guayanas. Su circunscripción morfológ
- `pensoft:zookeys.1285.182943` [BINOMIAL]  Argentina (Povolný 1989). However, the «U-shaped gnathos» of Azaptilia contrasts with the narrow,
- `pensoft:zookeys.1280.182768` [UNINOMIAL] relationship between the Hindu Kush and «Hazara» lineages, but the overall topology of t
- `pensoft:phytokeys.271.181141` [UNINOMIAL] eline above canyon, trail between Cerro «Candelaria» permanent plot #1 (2200 m) and high cam
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  currently known species of C. subgenus «Telamonia». In recent years they have also include
- `openalex:W4415449747` [BINOMIAL] ecímenes para el tratamiento del género «Aniba para» Colombia, se han identificado algunos e
- `pensoft:zookeys.1285.182943` [BINOMIAL] ft of scales on the hindwing, and has a «Y-shaped gnathos» in the genitalia.
- `pensoft:zookeys.1280.182768` [UNINOMIAL] relationship between the Hindu Kush and «Hazara» lineages was low. The mitochondrial-onl
- `pensoft:phytokeys.271.181141` [BINOMIAL]  is currently only known from the Cerro «Candelaria reserve» near Río Verde in Bosque Protector Cerr
- `openalex:W4415449747` [BINOMIAL] ustran cinco nuevas especies del género «Aniba para» Colombia pertenecientes al grupo “affin
- `pensoft:phytokeys.271.181141` [UNINOMIAL] ear Río Verde in Bosque Protector Cerro «Candelaria», a private reserve managed by Fundación
- `openalex:W4415449747` [UNINOMIAL] nsis sp. nov. crecen en los Andes de la «Cordillera» Oriental, A. anuliglandulosa y A. carde
- `openalex:W4415449747` [UNINOMIAL] anuliglandulosa y A. cardenasiana en la «Amazonia», y A. giraldo-canasii sp. nov. únicamen

## False negatives (30 of 60 recorded)

- `openalex:W4413245474` [UNINOMIAL] usions and Application of results : The «Sargassum» mixture, from the coast of Benin, displ
- `openalex:W4408296502` [BINOMIAL]  such planning for the European bison ( «Bison bonasus» ), Europe's largest land mammal current
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] eobacteria, and reveal robust new phyla «Synthermota» and Aquithermota. Monoderm Posibacteria
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED]  of reliable DNA-barcodes of species of «C. subgenus Telamonia» in the public sequence databases. This 
- `openalex:W4394689792` [UNINOMIAL] ingense sp. nov. belongs to the section «Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] reveal robust new phyla Synthermota and «Aquithermota». Monoderm Posibacteria and Mollicutes (
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] problems, even in difficult groups like «C. subgenus Telamonia», can be solved and consequently identif
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  being their sisters and rooted between «Filarchaeota» (=Proteoarchaeota, including 'Asgardia'
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] archaeota (=Proteoarchaeota, including '«Asgardia»') and Euryarchaeota sensu-lato (includi
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] % of all the currently known species of «C. subgenus Telamonia». In recent years they have also include
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lanctobacteria, and archaebacteria with «Planctobacteria»/Sphingobacteria. Integrated molecular/p
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] and archaebacteria with Planctobacteria/«Sphingobacteria». Integrated molecular/palaeontological 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] bacter and all its descendants. Class1. «Actinobacteriia» Stackebrandt et al. 1987 spelling corre
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] cted and emend. Cavalier-Smith Class 2. «Acidimicrobia» Norris 2013 (Acidimicrobium) Class 3. C
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] 2013 emend. Cavalier-Smith by including «Thermoleophila» Suzuki and Whitman 2013 (e.g. Rubrobact
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] diderm classes D; monoderms M) Class 1. «Halanaerobiia» cl. n. Cavalier-Smith (e.g. Halanaerobi
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] r-Smith (e.g. Halanaerobium) D Class 2. «Selenomonadia» cl. n. Cavalier-Smith (=invalid Negativ
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] tivicutes, e.g. Veillonella) D Class 3. «Clostridiia»+ cl. n. Cavalier-Smith (e.g. Clostridiu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] liobacterium, Sulfobacillus) M Class 4. «Bacillia» cl. n. Cavalier-Smith M Table 2 (contin
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] ubcl. n. Cavalier-Smith (e.g. Bacillus, «Lactobacilllus») M Subclass 2. Erysipelotrichiidae subc
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] Bacillus, Lactobacilllus) M Subclass 2. «Erysipelotrichiidae» subcl. n. Cavalier-Smith (e.g. Turiciba
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] ricibacter, Mycoplasma) M Subkingdom 4. «Neonegibacteria»* subk. n. Cavalier-Smith (the negibacte
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  group to Endobacteria) Infrakingdom 1. «Thermobacteria»* infrak. n. Cavalier-Smith Phylum 1. Sy
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] ia* infrak. n. Cavalier-Smith Phylum 1. «Synthermota» phyl. n. Cavalier-Smith 2019 Subphylum 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] yl. n. Cavalier-Smith 2019 Subphylum 1. «Synergistetes»** subphyl. n. Cavalier-Smith. Sole clas
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  Jonquetella, Synergistes) Subphylum 2. «Thermocalda» subphyl. n. Cavalier-Smith 2019 Class 1
