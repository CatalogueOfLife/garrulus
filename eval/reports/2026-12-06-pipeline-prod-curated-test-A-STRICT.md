# remote:http://localhost:18096-prod on curated / test (mode A, match STRICT)

Date: 2026-12-06

Documents: 80

Finder: pipeline 0.1.0-SNAPSHOT, config `5af6db8ca514bbf0581f1e77a241a66cb2bca27f2c3b550bc6e7b1deba92297c`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 621 | 20 | 79 | 0.969 | 0.887 | 0.926 |
| &nbsp;&nbsp;block:ABSTRACT | 157 | 10 | 16 | 0.940 | 0.908 | 0.924 |
| &nbsp;&nbsp;block:CAPTION | 186 | 1 | 61 | 0.995 | 0.753 | 0.857 |
| &nbsp;&nbsp;block:HEADING | 21 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 201 | 9 | 2 | 0.957 | 0.990 | 0.973 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 47 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;kind:ABBREVIATED | 163 | 0 | 3 | 1.000 | 0.982 | 0.991 |
| &nbsp;&nbsp;kind:BINOMIAL | 179 | 4 | 0 | 0.978 | 1.000 | 0.989 |
| &nbsp;&nbsp;kind:TRINOMIAL | 6 | 0 | 1 | 1.000 | 0.857 | 0.923 |
| &nbsp;&nbsp;kind:UNINOMIAL | 273 | 16 | 75 | 0.945 | 0.784 | 0.857 |
| &nbsp;&nbsp;lang:de | 2 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:en | 521 | 16 | 76 | 0.970 | 0.873 | 0.919 |
| &nbsp;&nbsp;lang:es | 20 | 4 | 3 | 0.833 | 0.870 | 0.851 |
| &nbsp;&nbsp;lang:fr | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:pt | 14 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 55 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:ACTS | 246 | 13 | 73 | 0.950 | 0.771 | 0.851 |
| &nbsp;&nbsp;stratum:BROAD_EN | 58 | 0 | 4 | 1.000 | 0.935 | 0.967 |
| &nbsp;&nbsp;stratum:NON_EN | 29 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:PENSOFT | 288 | 7 | 2 | 0.976 | 0.993 | 0.985 |
| acts | 50 | 3 | 40 | 0.943 | 0.556 | 0.699 |
| contexts | 15 | 21 | 18 | 0.417 | 0.455 | 0.435 |
| main subject | 7 | 88 | 5 | 0.074 | 0.583 | 0.131 |
| authorship | 59 | 15 | 67 | 0.797 | 0.468 | 0.590 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 4

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (20 of 20 recorded)

- `pensoft:phytokeys.271.181141` [UNINOMIAL] oquia Río Verde, Bosque Protector Cerro «Candelaria» (Fundación EcoMinga), upper Pastaza wat
- `pensoft:mycokeys.110.136844` [UNINOMIAL] ard the substrate, sulcate or glabrous. «Ostiolum» periphysate. Ascomatal wall leathery to
- `pensoft:phytokeys.248.123248` [UNINOMIAL] Ecuador. Imbabura: Ibarra. Parroquia: «Lita». Unpaved road heading south, near Rocaf
- `pensoft:mycokeys.124.171541` [UNINOMIAL] Bayesian inference analysis of «Entoloma» subg. Cubospora based on ITS, LSU, rpb2
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  DNA-barcodes of species of C. subgenus «Telamonia» in the public sequence databases. This 
- `openalex:W4403772617` [UNINOMIAL] urcatus sp. nov. ex Lophophorus lhuysii «Geoffroy» Saint-Hilaire, 1866; Goniocotes cacumen
- `openalex:W4415449747` [BINOMIAL] Antecedentes y Objetivos: «Aniba es» un género de árboles y arbustos pertene
- `pensoft:phytokeys.271.181141` [UNINOMIAL] eline above canyon, trail between Cerro «Candelaria» permanent plot #1 (2200 m) and high cam
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] en in difficult groups like C. subgenus «Telamonia», can be solved and consequently identif
- `openalex:W4403772617` [UNINOMIAL] alis sp. nov. ex Tetraogallus tibetanus «Gould», 1854; Goniocotes caoi sp. nov. ex Chry
- `openalex:W4415449747` [BINOMIAL] ecímenes para el tratamiento del género «Aniba para» Colombia, se han identificado algunos e
- `pensoft:phytokeys.271.181141` [BINOMIAL]  is currently only known from the Cerro «Candelaria reserve» near Río Verde in Bosque Protector Cerr
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] Cortinarius colorius (Bidaud) Niskanen, «Dima» & Liimat. comb. nov. IF 557484 Basionym
- `openalex:W4403772617` [UNINOMIAL] s caoi sp. nov. ex Chrysolophus pictus («Linnaeus», 1758); Goniocotes sarissa sp. nov. ex 
- `openalex:W4415449747` [BINOMIAL] ustran cinco nuevas especies del género «Aniba para» Colombia pertenecientes al grupo “affin
- `pensoft:phytokeys.271.181141` [UNINOMIAL] ear Río Verde in Bosque Protector Cerro «Candelaria», a private reserve managed by Fundación
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] 94) Cortinarius iners (Bidaud) Liimat., «Dima» & Niskanen comb. nov. IF 557485 Basiony
- `openalex:W4403772617` [UNINOMIAL] es sarissa sp. nov. ex Tragopan caboti («Gould», 1857). The altitudinal distribution of
- `openalex:W4415449747` [UNINOMIAL] nsis sp. nov. crecen en los Andes de la «Cordillera» Oriental, A. anuliglandulosa y A. carde
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  currently known species of C. subgenus «Telamonia». In recent years they have also include

## False negatives (30 of 79 recorded)

- `openalex:W4413245474` [UNINOMIAL] he results revealed that the mixture of «Sargassum» contained all the ten EAA, although it 
- `pensoft:zookeys.1285.182943` [UNINOMIAL] ayesian majority-rule consensus tree of «Azaptilia» azapensis Vargas, gen. nov. et sp. nov.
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
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `openalex:W4413245474` [UNINOMIAL] nt in protein and especially the EAA of «Sargassum», the possibility to replace the common 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] archaeota (=Proteoarchaeota, including '«Asgardia»') and Euryarchaeota sensu-lato (includi
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] % of all the currently known species of «C. subgenus Telamonia». In recent years they have also include
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lanctobacteria, and archaebacteria with «Planctobacteria»/Sphingobacteria. Integrated molecular/p
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] and archaebacteria with Planctobacteria/«Sphingobacteria». Integrated molecular/palaeontological 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] bacter and all its descendants. Class1. «Actinobacteriia» Stackebrandt et al. 1987 spelling corre
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] cted and emend. Cavalier-Smith Class 2. «Acidimicrobia» Norris 2013 (Acidimicrobium) Class 3. C
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] 2013 emend. Cavalier-Smith by including «Thermoleophila» Suzuki and Whitman 2013 (e.g. Rubrobact
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] g. Rubrobacter, Conexibacter) Phylum 2. «Endobacteria» Cavalier-Smith 1998 as subphylum stat. 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] diderm classes D; monoderms M) Class 1. «Halanaerobiia» cl. n. Cavalier-Smith (e.g. Halanaerobi
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] r-Smith (e.g. Halanaerobium) D Class 2. «Selenomonadia» cl. n. Cavalier-Smith (=invalid Negativ
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] tivicutes, e.g. Veillonella) D Class 3. «Clostridiia»+ cl. n. Cavalier-Smith (e.g. Clostridiu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lostridiia+ cl. n. Cavalier-Smith (e.g. «Clostridium», Heliobacterium, Sulfobacillus) M Class
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] liobacterium, Sulfobacillus) M Class 4. «Bacillia» cl. n. Cavalier-Smith M Table 2 (contin
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] illidae* subcl. n. Cavalier-Smith (e.g. «Bacillus», Lactobacilllus) M Subclass 2. Erysipel
