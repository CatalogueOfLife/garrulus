# pipeline-evidence-p13 on curated / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 71

Finder: pipeline 0.1.0-SNAPSHOT, config `aa89f38b7b9a9177fbc2f2caccd93936b7f0993896657858edcad16af33dc4d5`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 494 | 66 | 128 | 0.882 | 0.794 | 0.836 |
| &nbsp;&nbsp;block:ABSTRACT | 119 | 18 | 20 | 0.869 | 0.856 | 0.862 |
| &nbsp;&nbsp;block:CAPTION | 148 | 3 | 95 | 0.980 | 0.609 | 0.751 |
| &nbsp;&nbsp;block:HEADING | 18 | 0 | 3 | 1.000 | 0.857 | 0.923 |
| &nbsp;&nbsp;block:PARAGRAPH | 183 | 26 | 5 | 0.876 | 0.973 | 0.922 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 17 | 19 | 5 | 0.472 | 0.773 | 0.586 |
| &nbsp;&nbsp;kind:ABBREVIATED | 154 | 0 | 3 | 1.000 | 0.981 | 0.990 |
| &nbsp;&nbsp;kind:BINOMIAL | 167 | 8 | 3 | 0.954 | 0.982 | 0.968 |
| &nbsp;&nbsp;kind:TRINOMIAL | 7 | 0 | 2 | 1.000 | 0.778 | 0.875 |
| &nbsp;&nbsp;kind:UNINOMIAL | 166 | 58 | 120 | 0.741 | 0.580 | 0.651 |
| &nbsp;&nbsp;lang:en | 421 | 40 | 122 | 0.913 | 0.775 | 0.839 |
| &nbsp;&nbsp;lang:es | 16 | 11 | 5 | 0.593 | 0.762 | 0.667 |
| &nbsp;&nbsp;lang:fr | 4 | 2 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:pt | 14 | 1 | 0 | 0.933 | 1.000 | 0.966 |
| &nbsp;&nbsp;lang:und | 39 | 12 | 1 | 0.765 | 0.975 | 0.857 |
| &nbsp;&nbsp;stratum:ACTS | 166 | 28 | 117 | 0.856 | 0.587 | 0.696 |
| &nbsp;&nbsp;stratum:BROAD_EN | 40 | 5 | 5 | 0.889 | 0.889 | 0.889 |
| &nbsp;&nbsp;stratum:NON_EN | 20 | 7 | 1 | 0.741 | 0.952 | 0.833 |
| &nbsp;&nbsp;stratum:PENSOFT | 268 | 26 | 5 | 0.912 | 0.982 | 0.945 |
| acts | 43 | 1 | 43 | 0.977 | 0.500 | 0.662 |
| contexts | 15 | 19 | 17 | 0.441 | 0.469 | 0.455 |
| main subject | 5 | 70 | 6 | 0.067 | 0.455 | 0.116 |
| authorship | 58 | 14 | 62 | 0.806 | 0.483 | 0.604 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (30 of 66 recorded)

- `openalex:W4410859805` [UNINOMIAL] bundant at inshore sites throughout the «Pilbara» and Kimberley, and even offshore to Ash
- `openalex:W4410991980` [UNINOMIAL] sa ferganaensis Sheraliev & Peng, 2021 («Teleostei»: Nemacheilidae)
- `openalex:W4414511084` [UNINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda», Brachyura, Pilumnidae) based on molecu
- `openalex:W4413210974` [BINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera» × Elaeis guineensis (O×G), presentan va
- `openalex:W7216840899` [UNINOMIAL] una e Persistência de Atropelamentos na «Rodovia» SP-320 (SP)
- `openalex:W4416959617` [UNINOMIAL] lax dendrophila Belle, 1984, en Guyane («Odonata» : Libellulidae)
- `pensoft:bdj.13.e146229` [UNINOMIAL] observed on a leaf of Pueraria montana («Fabaceae») growing on a sunny, grassy hill (Fig. 
- `pensoft:bdj.14.e190624` [UNINOMIAL] ientificName: Cervaphis quercus; class: «Insecta»; order: Hemiptera; family: Aphididae; g
- `pensoft:zookeys.1280.182768` [UNINOMIAL] yan clades (G. himalayanus s.s. and the «Nepalese» lineage) and the Hazara lineage show de
- `pensoft:mycokeys.130.183564` [UNINOMIAL] «Saprobic» on dead twigs of Thalictrum sp. Sexual 
- `pensoft:bdj.12.e123575` [UNINOMIAL] gates atratulus (Schenck, 1852); order: «Hymenoptera»; family: Formicidae; taxonRank: species
- `pensoft:mycokeys.110.136844` [BINOMIAL]  (Partially adopted from Réblová 2006.) «Asexual morph». Hyphomycetous, dematiaceous; in cultur
- `pensoft:mycokeys.124.171541` [BINOMIAL] 11–22 μm, clavate, 4-spored, colorless. «Lamellar edge» heterogeneous. Cheilocystidia 28–89 × 7
- `pensoft:zookeys.1274.141366` [UNINOMIAL] e World (MEOW), and size range of world «Syrrhoe» species.
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] 5. Nitrospinia** cl. n. Cavalier-Smith («Nitrospinaceae»: Nitrospina) Subphylum 2. Acidobacteria
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] orked. Half of the Smith's synonyms are «Kauffman's» species. The error rate of Moser and He
- `openalex:W4403772617` [UNINOMIAL] ter, 1838, and Dictyocotes Kéler, 1940 («Phthiraptera»: Ischnocera), with descriptions of four
- `openalex:W4403399836` [UNINOMIAL] f the genus Schizotetranychus Trägårdh («Prostigmata»: Tetranychidae) from Saudi Arabia with 
- `openalex:W4405773338` [UNINOMIAL] Revision of the genus Amicula («Mollusca»: Polyplacophora: Mopaliidae)
- `openalex:W4403485334` [UNINOMIAL] Columnea conopurpurea («Gesneriaceae»), a New Pendulous Epiphytic Species fro
- `openalex:W4392694265` [UNINOMIAL] ee new species of Protoancylodiscoides («Monogenea»: Dactylogyridae) and biogeography of th
- `openalex:W4415449747` [UNINOMIAL] Cinco especies nuevas de Aniba («Lauraceae») de Colombia
- `openalex:W4410991980` [UNINOMIAL] nsis Sheraliev & Peng, 2021 (Teleostei: «Nemacheilidae»)
- `openalex:W4414511084` [UNINOMIAL] umnus Leach, 1816 (Decapoda, Brachyura, «Pilumnidae») based on molecular markers, with comme
- `openalex:W4413210974` [BINOMIAL] s interespecíficos de Elaeis oleifera × «Elaeis guineensis» (O×G), presentan variabilidad genética 
- `openalex:W4416959617` [UNINOMIAL] phila Belle, 1984, en Guyane (Odonata : «Libellulidae»)
- `pensoft:bdj.14.e190624` [UNINOMIAL] ass: Insecta; order: Hemiptera; family: «Aphididae»; genus: Cervaphis; taxonomicStatus: acc
- `pensoft:zookeys.1280.182768` [UNINOMIAL]  s.s. and the Nepalese lineage) and the «Hazara» lineage show deeper within-lineage subs
- `pensoft:mycokeys.130.183564` [UNINOMIAL] d twigs of Thalictrum sp. Sexual morph: «Ascomata» 190–250 μm high × 190–225 μm diam. (x̄ 
- `pensoft:bdj.12.e123575` [UNINOMIAL] nck, 1852); order: Hymenoptera; family: «Formicidae»; taxonRank: species; Location: island: 

## False negatives (30 of 128 recorded)

- `openalex:W4414511084` [UNINOMIAL] ong western Atlantic representatives of «Pilumnus» Leach, 1816 (Decapoda, Brachyura, Pilum
- `openalex:W7117575966` [UNINOMIAL] Investigation of «Cryptosporidium» Parasite Contamination in Broiler Chick
- `openalex:W4408296502` [BINOMIAL]  such planning for the European bison ( «Bison bonasus» ), Europe's largest land mammal current
- `openalex:W4413210974` [TRINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera × Elaeis guineensis» (O×G), presentan variabilidad genética 
- `pensoft:zookeys.1285.182943` [UNINOMIAL] «Azaptilia» Vargas gen. nov.
- `pensoft:bdj.13.e146229` [UNINOMIAL] «Coleoptera»
- `pensoft:zookeys.1280.182768` [UNINOMIAL] stan, and (iii) the western and central «Himalaya» of Nepal. Notably, the Himalayan clades
- `pensoft:mycokeys.130.183564` [UNINOMIAL] The epithet refers to the host genus “«Swietenia»”, from which the fungus was collected.
- `pensoft:zookeys.1216.135258` [UNINOMIAL] «Aruga» Holmes, 1908
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] phyly, that many 'rDNA-phyla' belong in «Proteobacteria», and reveal robust new phyla Synthermot
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] st complicated subgenus of Cortinarius, «Telamonia»
- `openalex:W4394689792` [BINOMIAL] ma dongtingense sp. nov. belongs to the «section Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Cinco especies nuevas de «Aniba» (Lauraceae) de Colombia
- `openalex:W4414511084` [UNINOMIAL] «Pilumnus» is a highly speciose brachyuran crab ge
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  Synthermota and Aquithermota. Monoderm «Posibacteria» and Mollicutes (two separate wall losse
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] leneck that hinders the study of fungi. «Cortinarius» is the largest genus of Agaricales with
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `openalex:W4414511084` [TRINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda, Brachyura, Pilumnidae») based on molecular markers, with comme
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] etic: multiple outer membrane losses in «Endobacteria» occurred separately from Actinobacteria
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] sters and rooted between Filarchaeota (=«Proteoarchaeota», including 'Asgardia') and Euryarchaeot
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED]  of reliable DNA-barcodes of species of «C. subgenus Telamonia» in the public sequence databases. This 
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] teoarchaeota, including 'Asgardia') and «Euryarchaeota» sensu-lato (including ultrasimplified '
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] problems, even in difficult groups like «C. subgenus Telamonia», can be solved and consequently identif
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] wo-domain trees group eukaryotes within «Planctobacteria», and archaebacteria with Planctobacteri
- `doi:10.1007/s13225-020-00459-1` [BINOMIAL] bly of barcoded species of Cortinarius, «subgen. Telamonia» in the public sequence databases. Also 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  of key pre-neomuran characters favours «Planctobacteria» only as ancestral to neomura, which app
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] % of all the currently known species of «C. subgenus Telamonia». In recent years they have also include
