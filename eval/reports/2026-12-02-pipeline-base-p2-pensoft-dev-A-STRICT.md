# pipeline-base-p2 on pensoft / dev (mode A, match STRICT)

Date: 2026-12-02

Documents: 100

Finder: pipeline 0.1.0-SNAPSHOT, config `b23d6b07c7c9b6f3977c6edefa84cb16dc2a2b824e48c319cd51ba65c2604f1a`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1213 recorded false positives, 500 of 1161 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 25955 | 1213 | 1161 | 0.955 | 0.957 | 0.956 |
| &nbsp;&nbsp;block:ABSTRACT | 882 | 16 | 39 | 0.982 | 0.958 | 0.970 |
| &nbsp;&nbsp;block:CAPTION | 2093 | 44 | 77 | 0.979 | 0.965 | 0.972 |
| &nbsp;&nbsp;block:FOOTNOTE | 67 | 6 | 2 | 0.918 | 0.971 | 0.944 |
| &nbsp;&nbsp;block:HEADING | 788 | 22 | 12 | 0.973 | 0.985 | 0.979 |
| &nbsp;&nbsp;block:PARAGRAPH | 14042 | 620 | 703 | 0.958 | 0.952 | 0.955 |
| &nbsp;&nbsp;block:TABLE_CELL | 7801 | 497 | 313 | 0.940 | 0.961 | 0.951 |
| &nbsp;&nbsp;block:TITLE | 282 | 8 | 15 | 0.972 | 0.949 | 0.961 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7661 | 37 | 165 | 0.995 | 0.979 | 0.987 |
| &nbsp;&nbsp;kind:BINOMIAL | 6931 | 547 | 65 | 0.927 | 0.991 | 0.958 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 5 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 383 | 28 | 33 | 0.932 | 0.921 | 0.926 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10980 | 596 | 898 | 0.949 | 0.924 | 0.936 |
| &nbsp;&nbsp;lang:en | 19956 | 697 | 1011 | 0.966 | 0.952 | 0.959 |
| &nbsp;&nbsp;lang:und | 5999 | 516 | 150 | 0.921 | 0.976 | 0.947 |
| acts | 156 | 137 | 9 | 0.532 | 0.945 | 0.681 |
| contexts | 190 | 472 | 1106 | 0.287 | 0.147 | 0.194 |
| main subject | 214 | 285 | 27 | 0.429 | 0.888 | 0.578 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 230

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 20667 | 21519 | 0.960 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7034 | 7661 | 0.918 |
| &nbsp;&nbsp;kind:BINOMIAL | 6764 | 6901 | 0.980 |
| &nbsp;&nbsp;kind:TRINOMIAL | 381 | 383 | 0.995 |
| &nbsp;&nbsp;kind:UNINOMIAL | 6488 | 6574 | 0.987 |

## False positives (30 of 1213 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL]  phylogenetic analyses of the ITS, LSU, «RPB»1, and RPB2 regions. The results of the 
- `pensoft:mycokeys.104.117872` [BINOMIAL] , Al-Rejaie S, Tanaka K, Dai D-Q (2024) «Paramphibambusa bambusicola» gen. et. sp. nov., Arecophila xishuangb
- `pensoft:phytokeys.275.192014` [UNINOMIAL] arczyk et al. 2021a). Namely, clade III «Orobancheae» Lam. & DC. includes: Aphyllon Mitch., B
- `pensoft:zookeys.1251.145353` [UNINOMIAL]  (2025) A taxonomic review of the genus «Eversmannia» Staudinger, 1871 (Lepidoptera, Uraniida
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum». The morphology and multi-gene phylogen
- `pensoft:zookeys.1273.176856` [ABBREVIATED] ipes (Thompson I. C. & Scott A., 1903), «S. longipes» sensu Por (1964), S. dissimilis (Fiers,
- `pensoft:zookeys.1195.115889` [UNINOMIAL] (2024) Two new ant species of the genus «Leptogenys» (Hymenoptera, Formicidae) from Hainan, 
- `pensoft:zookeys.1217.125780` [UNINOMIAL] S (2024) Three new species of the genus «Bambusiphaga» Huang & Ding, 1979 (Hemiptera, Fulgoroi
- `pensoft:bdj.12.e130385` [UNINOMIAL] 2018, Li et al. 2019, Wang et al. 2020, «Samarina» et al. 2021, Li et al. 2023), date-plum
- `pensoft:zookeys.1254.168429` [UNINOMIAL] ymenoptera, Ichneumonidae) from western «Amazonia»
- `pensoft:bdj.12.e132915` [BINOMIAL] «Dorylus kohli» indocili s Santschi, 1933
- `pensoft:zookeys.1218.126535` [UNINOMIAL] omic Odyssey: An annotated checklist of «Peromyscus» (Cricetidae, Rodentia) in Honduras. Zoo
- `pensoft:phytokeys.247.131353` [UNINOMIAL] 24) Nomenclature and systematics of two «Cocconeis» species (Bacillariophyta) from Lake Bai
- `pensoft:phytokeys.263.163351` [BINOMIAL] X-J, Zhou L-X, Zuo Z-Y, Dong S-Y (2025) «Dryopteris pycnolepis», a new fern species from northern Vietn
- `pensoft:mycokeys.141.209886` [UNINOMIAL] ily: Sporidesmiaceae Summa veg. Scand., «Sectio» Post
- `pensoft:zookeys.1293.199475` [UNINOMIAL] nomic approach combining morphology and «COI» sequences, with ASAP and GMYC methods: 
- `pensoft:zookeys.1219.134970` [BINOMIAL] o K, Motomura H (2024) Redescription of «Parascorpaena moultoni» (Whitley, 1961) (Actinopterygii, Scorpa
- `pensoft:mycokeys.123.161540` [UNINOMIAL] d taxa. Based on multi-locus (ITS, LSU, «TEF»1, and RBP1) and single-locus (ITS) phyl
- `pensoft:zookeys.1232.141693` [UNINOMIAL] do BS, Guerrero RJ (2025) The ant genus «Nesomyrmex» Wheeler (Formicidae, Myrmicinae) from t
- `pensoft:mycokeys.126.174148` [UNINOMIAL] o N-N, Qiu N, Zhou M, Ma J (2025) Novel «Helicotubeufia» and Tubeufia (Tubeufiaceae, Tubeufiales
- `pensoft:zookeys.1257.165617` [UNINOMIAL] ed evidence reveals a new subspecies of «Amolops» Cope, 1865 (Anura, Ranidae) from northe
- `pensoft:bdj.12.e72511` [UNINOMIAL] Culicoides «Latreille» (Diptera, Ceratopogonidae) of Colombia:
- `pensoft:zookeys.1260.167263` [BINOMIAL] oni F (2025) A new reef-dwelling coral, «Pavona giannii» sp. nov. (Scleractinia, Agariciidae), w
- `pensoft:mycokeys.136.188385` [UNINOMIAL] «Longipediperdon» (Lat.): referring to the basidiospores 
- `pensoft:phytokeys.252.134081` [BINOMIAL] Ojha R, Rai S, Schneider H (2025) «Typhonium morangense» (Araceae), a new species from the tropi
- `pensoft:zookeys.1276.183701` [UNINOMIAL] Order «DERMAPTERA» de Geer, 1773
- `pensoft:zookeys.1283.169111` [UNINOMIAL] ry, taxonomy and keys to the species of «Mysidae» (Crustacea, Mysida) from marine caves o
- `pensoft:bdj.12.e115464` [UNINOMIAL] ries of spiders (Arachnida, Araneae) of «Macaronesia» III: dry habitats of Cabo Verde Archipe
- `pensoft:mycokeys.127.173361` [BINOMIAL]  During the natural infection of hosts, «Ophiocordyceps fungi», along with other fungal species, form 
- `pensoft:zookeys.1264.140174` [BINOMIAL] r N, Dulias K, Wang J, Schwalb A (2025) «Heterocypris exodonta» sp. nov. (Ostracoda, Cyprididae), morph

## False negatives (30 of 1161 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] six clades and one singleton within the «Hyphodermella» core; three of these correspond to spec
- `pensoft:phytokeys.275.192014` [UNINOMIAL]  J.L. Contr., Gleadovia Gamble & Prain, «Kopsiopsis» (Beck) Beck, Mannagettaea Harry Sm., Or
- `pensoft:zookeys.1251.145353` [UNINOMIAL] ake and transferred it to the new genus «Eversmannia.» The distribution of Eversmannia is main
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum.» The morphology and multi-gene phylogene
- `pensoft:zookeys.1273.176856` [UNINOMIAL] s of the family Canuellidae Lang, 1944 («Copepoda», Canuelloida) from the Western Pacific 
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Key to species of «Leptogenys» found in China based on the worker cast
- `pensoft:zookeys.1217.125780` [UNINOMIAL] es name is derived from the Latin word “«striola»”, referring to forewing with a dark bro
- `pensoft:bdj.12.e130385` [ABBREVIATED] cular markers has hampered the study of «D. mun»’s genetic diversity and population stru
- `pensoft:zookeys.1254.168429` [UNINOMIAL]  name is derived from the Spanish word “«selva»”, meaning rainforest in South America. 
- `pensoft:bdj.12.e132915` [TRINOMIAL] «Dorylus kohli indocili» s Santschi, 1933
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Deer «mice», Peromyscus, thrive in diverse environm
- `pensoft:phytokeys.247.131353` [UNINOMIAL] s paper aims to typify the names of two «Cocconeis» taxa and to study their taxonomy and mo
- `pensoft:phytokeys.263.163351` [UNINOMIAL] rn Vietnam, with miscellaneous notes on «Dryopteris» sect. Splendentes (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL] «Macadamia»-growing regions provide favorable habit
- `pensoft:zookeys.1293.199475` [UNINOMIAL] Although genetic divergence between the «zonata» population of E. dasytoides and E. qinl
- `pensoft:zookeys.1232.141693` [UNINOMIAL] «Nesomyrmex» ants are small and live mostly on dead 
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Hainan Province, China. Thus, the genus «Helicotubeufia» now encapsulates four recognised specie
- `pensoft:zookeys.1257.165617` [ABBREVIATED]  a close phylogenetic relationship with «A. d. dafangensis» and is differentiated from the nominal 
- `pensoft:bdj.12.e72511` [ABBREVIATED] «C. (Hoffmania) hylas» Macfie, 1940 https://www.gbif.org/speci
- `pensoft:zookeys.1260.167263` [UNINOMIAL] ce. Despite the ecological relevance of «Pavona» corals, a taxonomic revision of the gen
- `pensoft:mycokeys.136.188385` [UNINOMIAL] «Fungi», encompassing mushrooms, molds, lichens
- `pensoft:zookeys.1276.183701` [BINOMIAL] Kirby (1903: 61): Singapore (as «Diplatys rideleyi»)
- `pensoft:zookeys.1283.169111` [UNINOMIAL] ersity. This also concerns the Mysidae («Crustacea»: Mysida) in the Caribbean sensu lato, h
- `pensoft:bdj.12.e115464` [UNINOMIAL] h exotic trees (e.g. Pinus canariensis, «Eucalyptus» and Cupressus) which constitute one of 
- `pensoft:mycokeys.127.173361` [UNINOMIAL]  During the natural infection of hosts, «Ophiocordyceps» fungi, along with other fungal species,
- `pensoft:zookeys.1264.140174` [ABBREVIATED] «H.» sp.
- `pensoft:zookeys.1223.138220` [TRINOMIAL] = «Sandracottus rotundus ab. reductus» Zimmermann, 1926
- `pensoft:zookeys.1293.201884` [UNINOMIAL] he exception of the mycetophagous genus «Ula», pediciid larvae are predatory. Most la
- `pensoft:zookeys.1204.123909` [ABBREVIATED] (Paradelius) chinensis He & Chen, 2000, «P. (P.) ghesquierei» De Saeger, 1942; P. (Sculptomyriola) ex
- `pensoft:zookeys.1201.123141` [UNINOMIAL] «Pectapalcohrus»
