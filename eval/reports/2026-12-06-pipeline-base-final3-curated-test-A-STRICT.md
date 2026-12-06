# pipeline-base-final3 on curated / test (mode A, match STRICT)

Date: 2026-12-06

Documents: 80

Finder: pipeline 0.1.0-SNAPSHOT, config `cea3e8b1347c3ef89da7e6bc84577993291a5f7afaf3315f80c8d7f7bfb77bf9`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 629 | 14 | 71 | 0.978 | 0.899 | 0.937 |
| &nbsp;&nbsp;block:ABSTRACT | 156 | 7 | 17 | 0.957 | 0.902 | 0.929 |
| &nbsp;&nbsp;block:CAPTION | 196 | 0 | 51 | 1.000 | 0.794 | 0.885 |
| &nbsp;&nbsp;block:HEADING | 21 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 200 | 7 | 3 | 0.966 | 0.985 | 0.976 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 47 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;kind:ABBREVIATED | 163 | 0 | 3 | 1.000 | 0.982 | 0.991 |
| &nbsp;&nbsp;kind:BINOMIAL | 178 | 3 | 1 | 0.983 | 0.994 | 0.989 |
| &nbsp;&nbsp;kind:TRINOMIAL | 6 | 0 | 1 | 1.000 | 0.857 | 0.923 |
| &nbsp;&nbsp;kind:UNINOMIAL | 282 | 11 | 66 | 0.962 | 0.810 | 0.880 |
| &nbsp;&nbsp;lang:de | 2 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:en | 529 | 9 | 68 | 0.983 | 0.886 | 0.932 |
| &nbsp;&nbsp;lang:es | 20 | 5 | 3 | 0.800 | 0.870 | 0.833 |
| &nbsp;&nbsp;lang:fr | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:pt | 14 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 55 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:ACTS | 254 | 8 | 65 | 0.969 | 0.796 | 0.874 |
| &nbsp;&nbsp;stratum:BROAD_EN | 57 | 0 | 5 | 1.000 | 0.919 | 0.958 |
| &nbsp;&nbsp;stratum:NON_EN | 29 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:PENSOFT | 289 | 6 | 1 | 0.980 | 0.997 | 0.988 |
| acts | 51 | 3 | 39 | 0.944 | 0.567 | 0.708 |
| contexts | 15 | 21 | 18 | 0.417 | 0.455 | 0.435 |
| main subject | 7 | 89 | 5 | 0.073 | 0.583 | 0.130 |
| authorship | 59 | 15 | 68 | 0.797 | 0.465 | 0.587 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (14 of 14 recorded)

- `pensoft:zookeys.1280.182768` [UNINOMIAL]  s.s. and the Nepalese lineage) and the «Hazara» lineage show deeper within-lineage subs
- `pensoft:phytokeys.271.181141` [BINOMIAL]  is currently only known from the Cerro «Candelaria reserve» near Río Verde in Bosque Protector Cerr
- `pensoft:mycokeys.110.136844` [UNINOMIAL] ard the substrate, sulcate or glabrous. «Ostiolum» periphysate. Ascomatal wall leathery to
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  DNA-barcodes of species of C. subgenus «Telamonia» in the public sequence databases. This 
- `openalex:W4415449747` [UNINOMIAL] nta mayor diversidad en la región de la «Amazonia» y Guayanas. Su circunscripción morfológ
- `pensoft:zookeys.1280.182768` [UNINOMIAL] In the concatenated ML analysis, the «Hazara» lineage was recovered as the earliest-d
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] en in difficult groups like C. subgenus «Telamonia», can be solved and consequently identif
- `openalex:W4415449747` [BINOMIAL] ecímenes para el tratamiento del género «Aniba para» Colombia, se han identificado algunos e
- `pensoft:zookeys.1280.182768` [UNINOMIAL] relationship between the Hindu Kush and «Hazara» lineages, but the overall topology of t
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  currently known species of C. subgenus «Telamonia». In recent years they have also include
- `openalex:W4415449747` [BINOMIAL] ustran cinco nuevas especies del género «Aniba para» Colombia pertenecientes al grupo “affin
- `pensoft:zookeys.1280.182768` [UNINOMIAL] relationship between the Hindu Kush and «Hazara» lineages was low. The mitochondrial-onl
- `openalex:W4415449747` [UNINOMIAL] nsis sp. nov. crecen en los Andes de la «Cordillera» Oriental, A. anuliglandulosa y A. carde
- `openalex:W4415449747` [UNINOMIAL] anuliglandulosa y A. cardenasiana en la «Amazonia», y A. giraldo-canasii sp. nov. únicamen

## False negatives (30 of 71 recorded)

- `openalex:W4413245474` [UNINOMIAL] he results revealed that the mixture of «Sargassum» contained all the ten EAA, although it 
- `openalex:W4408296502` [BINOMIAL]  such planning for the European bison ( «Bison bonasus» ), Europe's largest land mammal current
- `pensoft:mycokeys.124.171541` [TRINOMIAL] Bayesian inference analysis of «Entoloma subg. Cubospora» based on ITS, LSU, rpb2, and tef1 seque
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] eobacteria, and reveal robust new phyla «Synthermota» and Aquithermota. Monoderm Posibacteria
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED]  of reliable DNA-barcodes of species of «C. subgenus Telamonia» in the public sequence databases. This 
- `openalex:W4394689792` [UNINOMIAL] ingense sp. nov. belongs to the section «Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `openalex:W4413245474` [UNINOMIAL] usions and Application of results : The «Sargassum» mixture, from the coast of Benin, displ
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] reveal robust new phyla Synthermota and «Aquithermota». Monoderm Posibacteria and Mollicutes (
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] problems, even in difficult groups like «C. subgenus Telamonia», can be solved and consequently identif
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `openalex:W4413245474` [UNINOMIAL] ing fish feeding costs. The quantity of «Sargassum» required to make the fish feed will dep
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  being their sisters and rooted between «Filarchaeota» (=Proteoarchaeota, including 'Asgardia'
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] arcoded species of Cortinarius, subgen. «Telamonia» in the public sequence databases. Also 
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `openalex:W4413245474` [UNINOMIAL] nt in protein and especially the EAA of «Sargassum», the possibility to replace the common 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] archaeota (=Proteoarchaeota, including '«Asgardia»') and Euryarchaeota sensu-lato (includi
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lanctobacteria, and archaebacteria with «Planctobacteria»/Sphingobacteria. Integrated molecular/p
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] % of all the currently known species of «C. subgenus Telamonia». In recent years they have also include
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] and archaebacteria with Planctobacteria/«Sphingobacteria». Integrated molecular/palaeontological 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] bacter and all its descendants. Class1. «Actinobacteriia» Stackebrandt et al. 1987 spelling corre
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] cted and emend. Cavalier-Smith Class 2. «Acidimicrobia» Norris 2013 (Acidimicrobium) Class 3. C
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] 2013 emend. Cavalier-Smith by including «Thermoleophila» Suzuki and Whitman 2013 (e.g. Rubrobact
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] g. Rubrobacter, Conexibacter) Phylum 2. «Endobacteria» Cavalier-Smith 1998 as subphylum stat. 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] diderm classes D; monoderms M) Class 1. «Halanaerobiia» cl. n. Cavalier-Smith (e.g. Halanaerobi
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] r-Smith (e.g. Halanaerobium) D Class 2. «Selenomonadia» cl. n. Cavalier-Smith (=invalid Negativ
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] tivicutes, e.g. Veillonella) D Class 3. «Clostridiia»+ cl. n. Cavalier-Smith (e.g. Clostridiu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] liobacterium, Sulfobacillus) M Class 4. «Bacillia» cl. n. Cavalier-Smith M Table 2 (contin
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] ubcl. n. Cavalier-Smith (e.g. Bacillus, «Lactobacilllus») M Subclass 2. Erysipelotrichiidae subc
