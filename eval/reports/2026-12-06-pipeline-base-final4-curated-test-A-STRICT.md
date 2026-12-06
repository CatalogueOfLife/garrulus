# pipeline-base-final4 on curated / test (mode A, match STRICT)

Date: 2026-12-06

Documents: 80

Finder: pipeline 0.1.0-SNAPSHOT, config `8a4383ac592bb5e1eb2e7d48564ee6a0f96eb0485de3ea5bc19e9424d99bc20d`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 614 | 12 | 86 | 0.981 | 0.877 | 0.926 |
| &nbsp;&nbsp;block:ABSTRACT | 151 | 6 | 22 | 0.962 | 0.873 | 0.915 |
| &nbsp;&nbsp;block:CAPTION | 190 | 0 | 57 | 1.000 | 0.769 | 0.870 |
| &nbsp;&nbsp;block:HEADING | 19 | 0 | 2 | 1.000 | 0.905 | 0.950 |
| &nbsp;&nbsp;block:PARAGRAPH | 198 | 6 | 5 | 0.971 | 0.975 | 0.973 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 47 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;kind:ABBREVIATED | 163 | 0 | 3 | 1.000 | 0.982 | 0.991 |
| &nbsp;&nbsp;kind:BINOMIAL | 179 | 4 | 0 | 0.978 | 1.000 | 0.989 |
| &nbsp;&nbsp;kind:TRINOMIAL | 7 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;kind:UNINOMIAL | 265 | 8 | 83 | 0.971 | 0.761 | 0.853 |
| &nbsp;&nbsp;lang:de | 2 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:en | 515 | 8 | 82 | 0.985 | 0.863 | 0.920 |
| &nbsp;&nbsp;lang:es | 20 | 4 | 3 | 0.833 | 0.870 | 0.851 |
| &nbsp;&nbsp;lang:fr | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:pt | 14 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 54 | 0 | 1 | 1.000 | 0.982 | 0.991 |
| &nbsp;&nbsp;stratum:ACTS | 241 | 6 | 78 | 0.976 | 0.755 | 0.852 |
| &nbsp;&nbsp;stratum:BROAD_EN | 58 | 0 | 4 | 1.000 | 0.935 | 0.967 |
| &nbsp;&nbsp;stratum:NON_EN | 29 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:PENSOFT | 286 | 6 | 4 | 0.979 | 0.986 | 0.983 |
| acts | 51 | 2 | 39 | 0.962 | 0.567 | 0.713 |
| contexts | 15 | 19 | 18 | 0.441 | 0.455 | 0.448 |
| main subject | 7 | 88 | 5 | 0.074 | 0.583 | 0.131 |
| authorship | 58 | 15 | 64 | 0.795 | 0.475 | 0.595 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (12 of 12 recorded)

- `pensoft:zookeys.1280.182768` [UNINOMIAL]  s.s. and the Nepalese lineage) and the «Hazara» lineage show deeper within-lineage subs
- `pensoft:phytokeys.271.181141` [BINOMIAL]  is currently only known from the Cerro «Candelaria reserve» near Río Verde in Bosque Protector Cerr
- `pensoft:mycokeys.130.183564` [UNINOMIAL] itary and scattered, black, unilocular. «Peridium» 20–35 μm wide, composed of two layers, 
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  DNA-barcodes of species of C. subgenus «Telamonia» in the public sequence databases. This 
- `openalex:W4415449747` [BINOMIAL] Antecedentes y Objetivos: «Aniba es» un género de árboles y arbustos pertene
- `pensoft:zookeys.1280.182768` [UNINOMIAL] In the concatenated ML analysis, the «Hazara» lineage was recovered as the earliest-d
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] en in difficult groups like C. subgenus «Telamonia», can be solved and consequently identif
- `openalex:W4415449747` [BINOMIAL] ecímenes para el tratamiento del género «Aniba para» Colombia, se han identificado algunos e
- `pensoft:zookeys.1280.182768` [UNINOMIAL] relationship between the Hindu Kush and «Hazara» lineages, but the overall topology of t
- `openalex:W4415449747` [BINOMIAL] ustran cinco nuevas especies del género «Aniba para» Colombia pertenecientes al grupo “affin
- `pensoft:zookeys.1280.182768` [UNINOMIAL] relationship between the Hindu Kush and «Hazara» lineages was low. The mitochondrial-onl
- `openalex:W4415449747` [UNINOMIAL] nsis sp. nov. crecen en los Andes de la «Cordillera» Oriental, A. anuliglandulosa y A. carde

## False negatives (30 of 86 recorded)

- `openalex:W4413245474` [UNINOMIAL] he results revealed that the mixture of «Sargassum» contained all the ten EAA, although it 
- `pensoft:zookeys.1285.182943` [UNINOMIAL] «Azaptilia» Vargas gen. nov.
- `pensoft:bdj.14.e190624` [UNINOMIAL] r: Hemiptera; family: Aphididae; genus: «Cervaphis»; taxonomicStatus: accepted; Location: h
- `pensoft:mycokeys.130.183564` [UNINOMIAL] The epithet refers to the host genus “«Swietenia»”, from which the fungus was collected.
- `pensoft:zookeys.1216.135258` [UNINOMIAL] «Aruga» Holmes, 1908
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] phyly, that many 'rDNA-phyla' belong in «Proteobacteria», and reveal robust new phyla Synthermot
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED]  of reliable DNA-barcodes of species of «C. subgenus Telamonia» in the public sequence databases. This 
- `openalex:W4394689792` [UNINOMIAL] ingense sp. nov. belongs to the section «Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `openalex:W4413245474` [UNINOMIAL] usions and Application of results : The «Sargassum» mixture, from the coast of Benin, displ
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] eobacteria, and reveal robust new phyla «Synthermota» and Aquithermota. Monoderm Posibacteria
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] problems, even in difficult groups like «C. subgenus Telamonia», can be solved and consequently identif
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `openalex:W4413245474` [UNINOMIAL] ing fish feeding costs. The quantity of «Sargassum» required to make the fish feed will dep
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] reveal robust new phyla Synthermota and «Aquithermota». Monoderm Posibacteria and Mollicutes (
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] arcoded species of Cortinarius, subgen. «Telamonia» in the public sequence databases. Also 
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `openalex:W4413245474` [UNINOMIAL] nt in protein and especially the EAA of «Sargassum», the possibility to replace the common 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  Synthermota and Aquithermota. Monoderm «Posibacteria» and Mollicutes (two separate wall losse
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] etic: multiple outer membrane losses in «Endobacteria» occurred separately from Actinobacteria
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] % of all the currently known species of «C. subgenus Telamonia». In recent years they have also include
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  being their sisters and rooted between «Filarchaeota» (=Proteoarchaeota, including 'Asgardia'
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] sters and rooted between Filarchaeota (=«Proteoarchaeota», including 'Asgardia') and Euryarchaeot
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] archaeota (=Proteoarchaeota, including '«Asgardia»') and Euryarchaeota sensu-lato (includi
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] wo-domain trees group eukaryotes within «Planctobacteria», and archaebacteria with Planctobacteri
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lanctobacteria, and archaebacteria with «Planctobacteria»/Sphingobacteria. Integrated molecular/p
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] and archaebacteria with Planctobacteria/«Sphingobacteria». Integrated molecular/palaeontological 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  of key pre-neomuran characters favours «Planctobacteria» only as ancestral to neomura, which app
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] bacter and all its descendants. Class1. «Actinobacteriia» Stackebrandt et al. 1987 spelling corre
