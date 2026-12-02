# pipeline-evidence-p10 on curated / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 71

Finder: pipeline 0.1.0-SNAPSHOT, config `3edf93b68c3ad91b6eb4e2fc2516baf6ce3bf4afe619242e18210cbd484d52d5`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 508 | 63 | 114 | 0.890 | 0.817 | 0.852 |
| &nbsp;&nbsp;block:ABSTRACT | 120 | 17 | 19 | 0.876 | 0.863 | 0.870 |
| &nbsp;&nbsp;block:CAPTION | 160 | 3 | 83 | 0.982 | 0.658 | 0.788 |
| &nbsp;&nbsp;block:HEADING | 21 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 177 | 20 | 11 | 0.898 | 0.941 | 0.919 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 21 | 23 | 1 | 0.477 | 0.955 | 0.636 |
| &nbsp;&nbsp;kind:ABBREVIATED | 154 | 0 | 3 | 1.000 | 0.981 | 0.990 |
| &nbsp;&nbsp;kind:BINOMIAL | 168 | 4 | 2 | 0.977 | 0.988 | 0.982 |
| &nbsp;&nbsp;kind:TRINOMIAL | 7 | 0 | 2 | 1.000 | 0.778 | 0.875 |
| &nbsp;&nbsp;kind:UNINOMIAL | 179 | 59 | 107 | 0.752 | 0.626 | 0.683 |
| &nbsp;&nbsp;lang:en | 433 | 39 | 110 | 0.917 | 0.797 | 0.853 |
| &nbsp;&nbsp;lang:es | 17 | 9 | 4 | 0.654 | 0.810 | 0.723 |
| &nbsp;&nbsp;lang:fr | 4 | 2 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:pt | 14 | 1 | 0 | 0.933 | 1.000 | 0.966 |
| &nbsp;&nbsp;lang:und | 40 | 12 | 0 | 0.769 | 1.000 | 0.870 |
| &nbsp;&nbsp;stratum:ACTS | 175 | 29 | 108 | 0.858 | 0.618 | 0.719 |
| &nbsp;&nbsp;stratum:BROAD_EN | 43 | 6 | 2 | 0.878 | 0.956 | 0.915 |
| &nbsp;&nbsp;stratum:NON_EN | 20 | 7 | 1 | 0.741 | 0.952 | 0.833 |
| &nbsp;&nbsp;stratum:PENSOFT | 270 | 21 | 3 | 0.928 | 0.989 | 0.957 |
| acts | 47 | 2 | 39 | 0.959 | 0.547 | 0.696 |
| contexts | 15 | 21 | 17 | 0.417 | 0.469 | 0.441 |
| main subject | 6 | 82 | 5 | 0.068 | 0.545 | 0.121 |
| authorship | 59 | 15 | 65 | 0.797 | 0.476 | 0.596 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (30 of 63 recorded)

- `openalex:W4410859805` [UNINOMIAL] bundant at inshore sites throughout the «Pilbara» and Kimberley, and even offshore to Ash
- `openalex:W4410991980` [UNINOMIAL] sa ferganaensis Sheraliev & Peng, 2021 («Teleostei»: Nemacheilidae)
- `openalex:W4414511084` [UNINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda», Brachyura, Pilumnidae) based on molecu
- `openalex:W4413210974` [BINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera» × Elaeis guineensis (O×G), presentan va
- `openalex:W7216840899` [UNINOMIAL] una e Persistência de Atropelamentos na «Rodovia» SP-320 (SP)
- `openalex:W4416959617` [UNINOMIAL] lax dendrophila Belle, 1984, en Guyane («Odonata» : Libellulidae)
- `pensoft:bdj.13.e146229` [UNINOMIAL] observed on a leaf of Pueraria montana («Fabaceae») growing on a sunny, grassy hill (Fig. 
- `pensoft:bdj.14.e190624` [UNINOMIAL] ientificName: Cervaphis quercus; class: «Insecta»; order: Hemiptera; family: Aphididae; g
- `pensoft:zookeys.1256.162903` [UNINOMIAL] on tube. Photographs were stacked using «Helicon» Focus B (HeliconSoft, Ukraine) and plat
- `pensoft:zookeys.1280.182768` [UNINOMIAL]  s.s. and the Nepalese lineage) and the «Hazara» lineage show deeper within-lineage subs
- `pensoft:mycokeys.130.183564` [UNINOMIAL] itary and scattered, black, unilocular. «Peridium» 20–35 μm wide, composed of two layers, 
- `pensoft:bdj.12.e123575` [UNINOMIAL] gates atratulus (Schenck, 1852); order: «Hymenoptera»; family: Formicidae; taxonRank: species
- `pensoft:zookeys.1223.137184` [UNINOMIAL]  Aug. 2024; Shuo Liu leg.; KIZ 2024083. «Paratype». China • ♀; same locality; 24 Aug. 2024
- `pensoft:zookeys.1274.141366` [UNINOMIAL] e World (MEOW), and size range of world «Syrrhoe» species.
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] 5. Nitrospinia** cl. n. Cavalier-Smith («Nitrospinaceae»: Nitrospina) Subphylum 2. Acidobacteria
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
- `pensoft:bdj.14.e190624` [UNINOMIAL] ass: Insecta; order: Hemiptera; family: «Aphididae»; genus: Cervaphis; taxonomicStatus: acc
- `pensoft:zookeys.1280.182768` [UNINOMIAL] In the concatenated ML analysis, the «Hazara» lineage was recovered as the earliest-d
- `pensoft:mycokeys.130.183564` [UNINOMIAL]  lives on dead twigs of Thalictrum sp. («Ranunculaceae»), 25 September 2025, Achala Rathnayaka,
- `pensoft:bdj.12.e123575` [UNINOMIAL] nck, 1852); order: Hymenoptera; family: «Formicidae»; taxonRank: species; Location: island: 

## False negatives (30 of 114 recorded)

- `openalex:W4414511084` [UNINOMIAL] «Pilumnus» is a highly speciose brachyuran crab ge
- `openalex:W4413210974` [TRINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera × Elaeis guineensis» (O×G), presentan variabilidad genética 
- `pensoft:zookeys.1256.162903` [UNINOMIAL] to the checklist of the Indo-Australian «Glossamegilla» was compiled by examining the RMNH coll
- `pensoft:zookeys.1280.182768` [UNINOMIAL] stan, and (iii) the western and central «Himalaya» of Nepal. Notably, the Himalayan clades
- `pensoft:mycokeys.130.183564` [UNINOMIAL] The epithet refers to the host genus “«Swietenia»”, from which the fungus was collected.
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] phyly, that many 'rDNA-phyla' belong in «Proteobacteria», and reveal robust new phyla Synthermot
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] leneck that hinders the study of fungi. «Cortinarius» is the largest genus of Agaricales with
- `openalex:W4394689792` [BINOMIAL] ma dongtingense sp. nov. belongs to the «section Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `openalex:W4414511084` [TRINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda, Brachyura, Pilumnidae») based on molecular markers, with comme
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  Synthermota and Aquithermota. Monoderm «Posibacteria» and Mollicutes (two separate wall losse
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  of the important ectomycorrhizal genus «Cortinarius» and create a solid base for future taxo
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] etic: multiple outer membrane losses in «Endobacteria» occurred separately from Actinobacteria
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] ce as many as the largest type study of «Cortinarius» so far (Liimatainen et al. 2014). We we
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] sters and rooted between Filarchaeota (=«Proteoarchaeota», including 'Asgardia') and Euryarchaeot
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] ars old. This shows that most available «Cortinarius» type specimens can likely be sequenced 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] teoarchaeota, including 'Asgardia') and «Euryarchaeota» sensu-lato (including ultrasimplified '
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] ing the reliably of barcoded species of «Cortinarius», subgen. Telamonia in the public sequen
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] wo-domain trees group eukaryotes within «Planctobacteria», and archaebacteria with Planctobacteri
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL]  also has two good characters, odour of «Pelargonium» in the lamellae and narrow basidiospore
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  of key pre-neomuran characters favours «Planctobacteria» only as ancestral to neomura, which app
- `doi:10.1007/s13225-020-00459-1` [UNINOMIAL] ortinaires series for identification of «Cortinarius». However, the individual descriptions o
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] g. Rubrobacter, Conexibacter) Phylum 2. «Endobacteria» Cavalier-Smith 1998 as subphylum stat. 
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED]  of reliable DNA-barcodes of species of «C. subgenus Telamonia» in the public sequence databases. This 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] diderm classes D; monoderms M) Class 1. «Halanaerobiia» cl. n. Cavalier-Smith (e.g. Halanaerobi
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] problems, even in difficult groups like «C. subgenus Telamonia», can be solved and consequently identif
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lanaerobiia cl. n. Cavalier-Smith (e.g. «Halanaerobium») D Class 2. Selenomonadia cl. n. Cavali
- `doi:10.1007/s13225-020-00459-1` [BINOMIAL] bly of barcoded species of Cortinarius, «subgen. Telamonia» in the public sequence databases. Also 
