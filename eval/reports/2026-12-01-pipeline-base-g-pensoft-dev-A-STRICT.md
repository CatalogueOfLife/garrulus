# pipeline-base-g on pensoft / dev (mode A, match STRICT)

Date: 2026-12-01

Documents: 100

Finder: pipeline 0.1.0-SNAPSHOT, config `5af6db8ca514bbf0581f1e77a241a66cb2bca27f2c3b550bc6e7b1deba92297c`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1218 recorded false positives, 500 of 1268 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 25848 | 1218 | 1268 | 0.955 | 0.953 | 0.954 |
| &nbsp;&nbsp;block:ABSTRACT | 887 | 10 | 34 | 0.989 | 0.963 | 0.976 |
| &nbsp;&nbsp;block:CAPTION | 2086 | 53 | 84 | 0.975 | 0.961 | 0.968 |
| &nbsp;&nbsp;block:FOOTNOTE | 67 | 5 | 2 | 0.931 | 0.971 | 0.950 |
| &nbsp;&nbsp;block:HEADING | 780 | 13 | 20 | 0.984 | 0.975 | 0.979 |
| &nbsp;&nbsp;block:PARAGRAPH | 14033 | 655 | 712 | 0.955 | 0.952 | 0.954 |
| &nbsp;&nbsp;block:TABLE_CELL | 7711 | 477 | 403 | 0.942 | 0.950 | 0.946 |
| &nbsp;&nbsp;block:TITLE | 284 | 5 | 13 | 0.983 | 0.956 | 0.969 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7642 | 38 | 184 | 0.995 | 0.976 | 0.986 |
| &nbsp;&nbsp;kind:BINOMIAL | 6935 | 504 | 61 | 0.932 | 0.991 | 0.961 |
| &nbsp;&nbsp;kind:TRINOMIAL | 364 | 23 | 52 | 0.941 | 0.875 | 0.907 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10907 | 653 | 971 | 0.944 | 0.918 | 0.931 |
| &nbsp;&nbsp;lang:en | 19890 | 692 | 1077 | 0.966 | 0.949 | 0.957 |
| &nbsp;&nbsp;lang:und | 5958 | 526 | 191 | 0.919 | 0.969 | 0.943 |
| acts | 156 | 136 | 9 | 0.534 | 0.945 | 0.683 |
| contexts | 190 | 465 | 1106 | 0.290 | 0.147 | 0.195 |
| main subject | 214 | 283 | 27 | 0.431 | 0.888 | 0.580 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 230

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 20651 | 21480 | 0.961 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7033 | 7642 | 0.920 |
| &nbsp;&nbsp;kind:BINOMIAL | 6769 | 6905 | 0.980 |
| &nbsp;&nbsp;kind:TRINOMIAL | 363 | 364 | 0.997 |
| &nbsp;&nbsp;kind:UNINOMIAL | 6486 | 6569 | 0.987 |

## False positives (30 of 1218 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] six clades and one singleton within the «Hyphodermella core»; three of these correspond to species a
- `pensoft:mycokeys.104.117872` [BINOMIAL] , Al-Rejaie S, Tanaka K, Dai D-Q (2024) «Paramphibambusa bambusicola» gen. et. sp. nov., Arecophila xishuangb
- `pensoft:phytokeys.275.192014` [UNINOMIAL] arczyk et al. 2021a). Namely, clade III «Orobancheae» Lam. & DC. includes: Aphyllon Mitch., B
- `pensoft:zookeys.1251.145353` [UNINOMIAL]  (2025) A taxonomic review of the genus «Eversmannia» Staudinger, 1871 (Lepidoptera, Uraniida
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum». The morphology and multi-gene phylogen
- `pensoft:zookeys.1273.176856` [ABBREVIATED] ipes (Thompson I. C. & Scott A., 1903), «S. longipes» sensu Por (1964), S. dissimilis (Fiers,
- `pensoft:zookeys.1195.115889` [UNINOMIAL] (2024) Two new ant species of the genus «Leptogenys» (Hymenoptera, Formicidae) from Hainan, 
- `pensoft:zookeys.1217.125780` [UNINOMIAL] S (2024) Three new species of the genus «Bambusiphaga» Huang & Ding, 1979 (Hemiptera, Fulgoroi
- `pensoft:bdj.12.e130385` [UNINOMIAL] 2018, Li et al. 2019, Wang et al. 2020, «Samarina» et al. 2021, Li et al. 2023), date-plum
- `pensoft:zookeys.1254.168429` [UNINOMIAL] inen A, Österman EM, Kaunisto KM (2025) «Amazoboea», a new genus of Darwin wasps (Hymenopte
- `pensoft:bdj.12.e132915` [UNINOMIAL] misidentified for Oecophylla longinoda («Latreille», 1802); Tetramorium decem Forel, 1913 h
- `pensoft:zookeys.1218.126535` [UNINOMIAL] omic Odyssey: An annotated checklist of «Peromyscus» (Cricetidae, Rodentia) in Honduras. Zoo
- `pensoft:phytokeys.247.131353` [UNINOMIAL] 24) Nomenclature and systematics of two «Cocconeis» species (Bacillariophyta) from Lake Bai
- `pensoft:phytokeys.263.163351` [BINOMIAL] X-J, Zhou L-X, Zuo Z-Y, Dong S-Y (2025) «Dryopteris pycnolepis», a new fern species from northern Vietn
- `pensoft:mycokeys.141.209886` [UNINOMIAL] Crous, Wang, Jiao, Huang, Pu, Zhu & Li, «Persoonia» 47: 128 (2021)
- `pensoft:zookeys.1293.199475` [UNINOMIAL] -Q, Che Y-L (2026) Three new species of «Eucorydia» Hebard, 1929 (Blattodea, Corydioidea, C
- `pensoft:zookeys.1219.134970` [BINOMIAL] o K, Motomura H (2024) Redescription of «Parascorpaena moultoni» (Whitley, 1961) (Actinopterygii, Scorpa
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Y, Niu Q-H, Hui F-L (2025) Phylogeny of «Phyllozyma» (Spiculogloeaceae, Spiculogloeales) wit
- `pensoft:zookeys.1232.141693` [UNINOMIAL] do BS, Guerrero RJ (2025) The ant genus «Nesomyrmex» Wheeler (Formicidae, Myrmicinae) from t
- `pensoft:mycokeys.126.174148` [UNINOMIAL] o N-N, Qiu N, Zhou M, Ma J (2025) Novel «Helicotubeufia» and Tubeufia (Tubeufiaceae, Tubeufiales
- `pensoft:zookeys.1257.165617` [UNINOMIAL] ed evidence reveals a new subspecies of «Amolops» Cope, 1865 (Anura, Ranidae) from northe
- `pensoft:bdj.12.e72511` [UNINOMIAL] Culicoides «Latreille» (Diptera, Ceratopogonidae) of Colombia:
- `pensoft:zookeys.1260.167263` [UNINOMIAL] s than half a corallite diameter apart. «Corallites» arrangement is thamnasteroid and series
- `pensoft:mycokeys.136.188385` [UNINOMIAL] «Longipediperdon» (Lat.): referring to the basidiospores 
- `pensoft:phytokeys.252.134081` [BINOMIAL] Ojha R, Rai S, Schneider H (2025) «Typhonium morangense» (Araceae), a new species from the tropi
- `pensoft:zookeys.1276.183701` [UNINOMIAL] Order «DERMAPTERA» de Geer, 1773
- `pensoft:zookeys.1283.169111` [UNINOMIAL] ry, taxonomy and keys to the species of «Mysidae» (Crustacea, Mysida) from marine caves o
- `pensoft:bdj.12.e115464` [BINOMIAL] m, Sonchus daltonii, Tolpis farinulosa, «Umbilicus schmidtii»). Other mountainous regions, such as Pi
- `pensoft:mycokeys.127.173361` [BINOMIAL]  and morphology reveal two new species, «Ophiocordyceps ramosa» sp. nov. (Ophiocordycipitaceae) and Lep
- `pensoft:zookeys.1264.140174` [BINOMIAL] r N, Dulias K, Wang J, Schwalb A (2025) «Heterocypris exodonta» sp. nov. (Ostracoda, Cyprididae), morph

## False negatives (30 of 1268 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] six clades and one singleton within the «Hyphodermella» core; three of these correspond to spec
- `pensoft:phytokeys.275.192014` [UNINOMIAL]  J.L. Contr., Gleadovia Gamble & Prain, «Kopsiopsis» (Beck) Beck, Mannagettaea Harry Sm., Or
- `pensoft:zookeys.1251.145353` [UNINOMIAL] ake and transferred it to the new genus «Eversmannia.» The distribution of Eversmannia is main
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum.» The morphology and multi-gene phylogene
- `pensoft:zookeys.1273.176856` [UNINOMIAL] tionships among the copepod families of «Harpacticoida», originally grouped these families into
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Key to species of «Leptogenys» found in China based on the worker cast
- `pensoft:zookeys.1217.125780` [UNINOMIAL] es name is derived from the Latin word “«striola»”, referring to forewing with a dark bro
- `pensoft:bdj.12.e130385` [ABBREVIATED] cular markers has hampered the study of «D. mun»’s genetic diversity and population stru
- `pensoft:zookeys.1254.168429` [UNINOMIAL]  name is derived from the Spanish word “«selva»”, meaning rainforest in South America. 
- `pensoft:bdj.12.e132915` [UNINOMIAL] «APOMYRMINAE»
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Deer «mice», Peromyscus, thrive in diverse environm
- `pensoft:phytokeys.247.131353` [UNINOMIAL] s paper aims to typify the names of two «Cocconeis» taxa and to study their taxonomy and mo
- `pensoft:phytokeys.263.163351` [UNINOMIAL] rn Vietnam, with miscellaneous notes on «Dryopteris» sect. Splendentes (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL] «Macadamia»-growing regions provide favorable habit
- `pensoft:zookeys.1293.199475` [UNINOMIAL] Although genetic divergence between the «zonata» population of E. dasytoides and E. qinl
- `pensoft:zookeys.1232.141693` [UNINOMIAL] «Nesomyrmex» ants are small and live mostly on dead 
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Hainan Province, China. Thus, the genus «Helicotubeufia» now encapsulates four recognised specie
- `pensoft:zookeys.1257.165617` [ABBREVIATED]  a close phylogenetic relationship with «A. d. dafangensis» and is differentiated from the nominal 
- `pensoft:bdj.12.e72511` [UNINOMIAL] «Forcipomyia (Lasiohelea)» sp. Meta: Vistahermosa (n = 1); Guaviar
- `pensoft:zookeys.1260.167263` [UNINOMIAL] ce. Despite the ecological relevance of «Pavona» corals, a taxonomic revision of the gen
- `pensoft:mycokeys.136.188385` [UNINOMIAL] «Fungi», encompassing mushrooms, molds, lichens
- `pensoft:zookeys.1276.183701` [UNINOMIAL] ra form a monophyletic clade within the «Polyneoptera» (Jarvis et al. 2005; Wipfler et al. 202
- `pensoft:zookeys.1283.169111` [ABBREVIATED] Iliffe (1986a) with some reservation as «H.» (Olivaemysis) aff. guitarti from sponge
- `pensoft:bdj.12.e115464` [TRINOMIAL] e Archipelago, to which the citation of «Devade cf. indistincta» is added after a survey in the Island o
- `pensoft:mycokeys.127.173361` [UNINOMIAL]  During the natural infection of hosts, «Ophiocordyceps» fungi, along with other fungal species,
- `pensoft:zookeys.1264.140174` [TRINOMIAL]  to specimens previously referred to as «Heterocypris aff. salina» by Vences et al. (2024) and as Heterocy
- `pensoft:zookeys.1223.138220` [TRINOMIAL] = «Sandracottus rotundus ab. reductus» Zimmermann, 1926
- `pensoft:zookeys.1293.201884` [UNINOMIAL] examination of many museum collections, «Nipponomyia» crane flies from the Korean Peninsula w
- `pensoft:zookeys.1204.123909` [UNINOMIAL] ing species are transferred to subgenus «Paradelius (Sculptomyriola)»: P. (Sc.) extremiorientalis (Belokobyls
- `pensoft:zookeys.1201.123141` [UNINOMIAL] «Pectapalcohrus»
