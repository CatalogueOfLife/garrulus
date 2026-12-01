# pipeline-evidence-p5t on curated / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 71

Finder: pipeline 0.1.0-SNAPSHOT, config `4ebbc6d7ae9103079996fcf539f0a2dc7594e760919030f4a2dd68df33c573b3`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 533 | 65 | 89 | 0.891 | 0.857 | 0.874 |
| &nbsp;&nbsp;block:ABSTRACT | 123 | 18 | 16 | 0.872 | 0.885 | 0.879 |
| &nbsp;&nbsp;block:CAPTION | 174 | 3 | 69 | 0.983 | 0.716 | 0.829 |
| &nbsp;&nbsp;block:HEADING | 21 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 185 | 24 | 3 | 0.885 | 0.984 | 0.932 |
| &nbsp;&nbsp;block:TABLE_CELL | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 21 | 20 | 1 | 0.512 | 0.955 | 0.667 |
| &nbsp;&nbsp;kind:ABBREVIATED | 156 | 0 | 1 | 1.000 | 0.994 | 0.997 |
| &nbsp;&nbsp;kind:BINOMIAL | 167 | 5 | 3 | 0.971 | 0.982 | 0.977 |
| &nbsp;&nbsp;kind:TRINOMIAL | 7 | 0 | 2 | 1.000 | 0.778 | 0.875 |
| &nbsp;&nbsp;kind:UNINOMIAL | 203 | 60 | 83 | 0.772 | 0.710 | 0.740 |
| &nbsp;&nbsp;lang:en | 458 | 39 | 85 | 0.922 | 0.843 | 0.881 |
| &nbsp;&nbsp;lang:es | 17 | 10 | 4 | 0.630 | 0.810 | 0.708 |
| &nbsp;&nbsp;lang:fr | 4 | 2 | 0 | 0.667 | 1.000 | 0.800 |
| &nbsp;&nbsp;lang:pt | 14 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 40 | 14 | 0 | 0.741 | 1.000 | 0.851 |
| &nbsp;&nbsp;stratum:ACTS | 198 | 28 | 85 | 0.876 | 0.700 | 0.778 |
| &nbsp;&nbsp;stratum:BROAD_EN | 43 | 6 | 2 | 0.878 | 0.956 | 0.915 |
| &nbsp;&nbsp;stratum:NON_EN | 20 | 6 | 1 | 0.769 | 0.952 | 0.851 |
| &nbsp;&nbsp;stratum:PENSOFT | 272 | 25 | 1 | 0.916 | 0.996 | 0.954 |
| acts | 47 | 2 | 39 | 0.959 | 0.547 | 0.696 |
| contexts | 15 | 21 | 17 | 0.417 | 0.469 | 0.441 |
| main subject | 6 | 79 | 5 | 0.071 | 0.545 | 0.125 |
| authorship | 59 | 15 | 65 | 0.797 | 0.476 | 0.596 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 3

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (30 of 65 recorded)

- `openalex:W4410859805` [UNINOMIAL] bundant at inshore sites throughout the «Pilbara» and Kimberley, and even offshore to Ash
- `openalex:W4410991980` [UNINOMIAL] sa ferganaensis Sheraliev & Peng, 2021 («Teleostei»: Nemacheilidae)
- `openalex:W4414511084` [UNINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda», Brachyura, Pilumnidae) based on molecu
- `openalex:W4413210974` [BINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera» × Elaeis guineensis (O×G), presentan va
- `openalex:W4416959617` [UNINOMIAL] lax dendrophila Belle, 1984, en Guyane («Odonata» : Libellulidae)
- `pensoft:bdj.13.e146229` [UNINOMIAL] observed on a leaf of Pueraria montana («Fabaceae») growing on a sunny, grassy hill (Fig. 
- `pensoft:bdj.14.e190624` [UNINOMIAL] ientificName: Cervaphis quercus; class: «Insecta»; order: Hemiptera; family: Aphididae; g
- `pensoft:zookeys.1256.162903` [UNINOMIAL] on tube. Photographs were stacked using «Helicon» Focus B (HeliconSoft, Ukraine) and plat
- `pensoft:zookeys.1280.182768` [UNINOMIAL]  s.s. and the Nepalese lineage) and the «Hazara» lineage show deeper within-lineage subs
- `pensoft:mycokeys.130.183564` [UNINOMIAL] he septum, rough-walled. Asexual morph: «Saprobic» on the dead twigs of Thalictrum sp. Coe
- `pensoft:bdj.12.e123575` [UNINOMIAL] gates atratulus (Schenck, 1852); order: «Hymenoptera»; family: Formicidae; taxonRank: species
- `pensoft:zookeys.1274.141366` [UNINOMIAL] e World (MEOW), and size range of world «Syrrhoe» species.
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] 5. Nitrospinia** cl. n. Cavalier-Smith («Nitrospinaceae»: Nitrospina) Subphylum 2. Acidobacteria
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
- `pensoft:bdj.14.e190624` [UNINOMIAL] rvaphis quercus; class: Insecta; order: «Hemiptera»; family: Aphididae; genus: Cervaphis; t
- `pensoft:zookeys.1280.182768` [UNINOMIAL] In the concatenated ML analysis, the «Hazara» lineage was recovered as the earliest-d
- `pensoft:mycokeys.130.183564` [UNINOMIAL] 4 h. Germ tubes produced at one side of «Conidia». Colonies on PDA reaching 2–3.5 cm diam
- `pensoft:bdj.12.e123575` [UNINOMIAL] nck, 1852); order: Hymenoptera; family: «Formicidae»; taxonRank: species; Location: island: 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  cl. n. Cavalier-Smith (Nitrospinaceae: «Nitrospina») Subphylum 2. Acidobacteria** Cavalier-
- `openalex:W4403772617` [UNINOMIAL]  Dictyocotes Kéler, 1940 (Phthiraptera: «Ischnocera»), with descriptions of four new species
- `openalex:W4403399836` [UNINOMIAL] chizotetranychus Trägårdh (Prostigmata: «Tetranychidae») from Saudi Arabia with the description

## False negatives (30 of 89 recorded)

- `openalex:W4414511084` [TRINOMIAL] epresentatives of Pilumnus Leach, 1816 («Decapoda, Brachyura, Pilumnidae») based on molecular markers, with comme
- `openalex:W4408296502` [BINOMIAL]  such planning for the European bison ( «Bison bonasus» ), Europe's largest land mammal current
- `openalex:W4413210974` [TRINOMIAL] a producir híbridos interespecíficos de «Elaeis oleifera × Elaeis guineensis» (O×G), presentan variabilidad genética 
- `pensoft:zookeys.1256.162903` [UNINOMIAL] to the checklist of the Indo-Australian «Glossamegilla» was compiled by examining the RMNH coll
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] phyly, that many 'rDNA-phyla' belong in «Proteobacteria», and reveal robust new phyla Synthermot
- `doi:10.1007/s13225-020-00459-1` [BINOMIAL] bly of barcoded species of Cortinarius, «subgen. Telamonia» in the public sequence databases. Also 
- `openalex:W4394689792` [BINOMIAL] ma dongtingense sp. nov. belongs to the «section Strigiles» sensu H. Peragallo and it is characteri
- `openalex:W4415449747` [UNINOMIAL] Antecedentes y Objetivos: «Aniba» es un género de árboles y arbustos pert
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  Synthermota and Aquithermota. Monoderm «Posibacteria» and Mollicutes (two separate wall losse
- `doi:10.1007/s13225-020-00459-1` [ABBREVIATED] % of all the currently known species of «C. subgenus Telamonia». In recent years they have also include
- `openalex:W4415449747` [UNINOMIAL] ecímenes para el tratamiento del género «Aniba» para Colombia, se han identificado algu
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] etic: multiple outer membrane losses in «Endobacteria» occurred separately from Actinobacteria
- `openalex:W4415449747` [UNINOMIAL] ustran cinco nuevas especies del género «Aniba» para Colombia pertenecientes al grupo “
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] sters and rooted between Filarchaeota (=«Proteoarchaeota», including 'Asgardia') and Euryarchaeot
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] teoarchaeota, including 'Asgardia') and «Euryarchaeota» sensu-lato (including ultrasimplified '
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] wo-domain trees group eukaryotes within «Planctobacteria», and archaebacteria with Planctobacteri
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL]  of key pre-neomuran characters favours «Planctobacteria» only as ancestral to neomura, which app
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] g. Rubrobacter, Conexibacter) Phylum 2. «Endobacteria» Cavalier-Smith 1998 as subphylum stat. 
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] diderm classes D; monoderms M) Class 1. «Halanaerobiia» cl. n. Cavalier-Smith (e.g. Halanaerobi
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] lanaerobiia cl. n. Cavalier-Smith (e.g. «Halanaerobium») D Class 2. Selenomonadia cl. n. Cavali
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] mith (the negibacterial sister group to «Endobacteria») Infrakingdom 1. Thermobacteria* infrak
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] yl. n. Cavalier-Smith 2019 Subphylum 1. «Synergistetes»** subphyl. n. Cavalier-Smith. Sole clas
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] order Deinococcales Rainey et al. 1997 («Deinococcus», Truepara) Class 2. Thermia cl. n. Cava
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] . 1997 (Deinococcus, Truepara) Class 2. «Thermia» cl. n. Cavalier-Smith. Description: eub
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] osta 2002. (e.g. Meiothermus) Phylum 3. «Fusobacteria» Garrity and Holt 2012. Sole class Fusob
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] bacteriia Staley and Whitman 2012 (e.g. «Leptotrichia», Ilyobacter) Phylum 4. Aquithermota phy
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] mith 2019 (sister group to infrakingdom «Gracilicutes») Class 1. Aquificia** cl. n. Cavalier-S
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] .g. Thermodesulfatator) Infrakingdom 2. «Gracilicutes»* Cavalier-Smith 2006 Parvkingdom 1. Pro
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] tes* Cavalier-Smith 2006 Parvkingdom 1. «Proteobacteria» parvk. n. Cavalier-Smith. Description a
- `doi:10.1007/s00709-019-01442-7` [UNINOMIAL] valier-Smith. Description as for phylum «Proteobacteria». Phylum 1. Proteobacteria Stackebrandt 
