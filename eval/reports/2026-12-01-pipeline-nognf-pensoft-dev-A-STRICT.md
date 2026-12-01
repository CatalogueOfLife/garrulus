# pipeline-nognf on pensoft / dev (mode A, match STRICT)

Date: 2026-12-01

Documents: 100

Finder: pipeline 0.1.0-SNAPSHOT, config `ffd95af37019bc7ea86a8a9113d47c9cb4eb8814d77ac6ff064ba0a056e45cba`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1382 recorded false positives, 500 of 2034 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 25082 | 1382 | 2034 | 0.948 | 0.925 | 0.936 |
| &nbsp;&nbsp;block:ABSTRACT | 878 | 30 | 43 | 0.967 | 0.953 | 0.960 |
| &nbsp;&nbsp;block:CAPTION | 2036 | 24 | 134 | 0.988 | 0.938 | 0.963 |
| &nbsp;&nbsp;block:FOOTNOTE | 67 | 4 | 2 | 0.944 | 0.971 | 0.957 |
| &nbsp;&nbsp;block:HEADING | 739 | 37 | 61 | 0.952 | 0.924 | 0.938 |
| &nbsp;&nbsp;block:PARAGRAPH | 13630 | 605 | 1115 | 0.957 | 0.924 | 0.941 |
| &nbsp;&nbsp;block:TABLE_CELL | 7451 | 670 | 663 | 0.917 | 0.918 | 0.918 |
| &nbsp;&nbsp;block:TITLE | 281 | 12 | 16 | 0.959 | 0.946 | 0.953 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7477 | 30 | 349 | 0.996 | 0.955 | 0.975 |
| &nbsp;&nbsp;kind:BINOMIAL | 6898 | 510 | 98 | 0.931 | 0.986 | 0.958 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 2 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 337 | 3 | 79 | 0.991 | 0.810 | 0.892 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10370 | 837 | 1508 | 0.925 | 0.873 | 0.898 |
| &nbsp;&nbsp;lang:en | 19276 | 811 | 1691 | 0.960 | 0.919 | 0.939 |
| &nbsp;&nbsp;lang:und | 5806 | 571 | 343 | 0.910 | 0.944 | 0.927 |
| acts | 156 | 119 | 9 | 0.567 | 0.945 | 0.709 |
| contexts | 190 | 452 | 1106 | 0.296 | 0.147 | 0.196 |
| main subject | 224 | 291 | 17 | 0.435 | 0.929 | 0.593 |

Gold names inside a longer rejected candidate (absorbed): 129

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 20494 | 21039 | 0.974 |
| &nbsp;&nbsp;kind:ABBREVIATED | 6978 | 7477 | 0.933 |
| &nbsp;&nbsp;kind:BINOMIAL | 6865 | 6868 | 1.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 337 | 337 | 1.000 |
| &nbsp;&nbsp;kind:UNINOMIAL | 6314 | 6357 | 0.993 |

## False positives (30 of 1382 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Telleria MT (2026) Revisiting the genus «Hyphodermella» (Basidiomycota, Polyporales) with descr
- `pensoft:mycokeys.104.117872` [UNINOMIAL] otongensis spp. nov. in Cainiaceae from «Yunnan», China
- `pensoft:phytokeys.275.192014` [UNINOMIAL] arczyk et al. 2021a). Namely, clade III «Orobancheae» Lam. & DC. includes: Aphyllon Mitch., B
- `pensoft:zookeys.1251.145353` [UNINOMIAL]  (2025) A taxonomic review of the genus «Eversmannia» Staudinger, 1871 (Lepidoptera, Uraniida
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum». The morphology and multi-gene phylogen
- `pensoft:zookeys.1273.176856` [ABBREVIATED] ipes (Thompson I. C. & Scott A., 1903), «S. longipes» sensu Por (1964), S. dissimilis (Fiers,
- `pensoft:zookeys.1195.115889` [UNINOMIAL] ptogenys (Hymenoptera, Formicidae) from «Hainan», China, with a key to the known Chinese
- `pensoft:zookeys.1217.125780` [UNINOMIAL] S (2024) Three new species of the genus «Bambusiphaga» Huang & Ding, 1979 (Hemiptera, Fulgoroi
- `pensoft:bdj.12.e130385` [UNINOMIAL] 2018, Li et al. 2019, Wang et al. 2020, «Samarina» et al. 2021, Li et al. 2023), date-plum
- `pensoft:zookeys.1254.168429` [UNINOMIAL] ymenoptera, Ichneumonidae) from western «Amazonia»
- `pensoft:bdj.12.e132915` [INFRAGENERIC] pecimens and those present at UCDC from «Wamba (Kwilu)» collected by Heydon in 2006 and by Chap
- `pensoft:zookeys.1218.126535` [UNINOMIAL] omic Odyssey: An annotated checklist of «Peromyscus» (Cricetidae, Rodentia) in Honduras. Zoo
- `pensoft:phytokeys.247.131353` [UNINOMIAL] 24) Nomenclature and systematics of two «Cocconeis» species (Bacillariophyta) from Lake Bai
- `pensoft:phytokeys.263.163351` [BINOMIAL] X-J, Zhou L-X, Zuo Z-Y, Dong S-Y (2025) «Dryopteris pycnolepis», a new fern species from northern Vietn
- `pensoft:mycokeys.141.209886` [UNINOMIAL] ily: Sporidesmiaceae Summa veg. Scand., «Sectio» Post
- `pensoft:zookeys.1293.199475` [UNINOMIAL] -Q, Che Y-L (2026) Three new species of «Eucorydia» Hebard, 1929 (Blattodea, Corydioidea, C
- `pensoft:zookeys.1219.134970` [UNINOMIAL] es, Micronesia, Indonesia, Timor-Leste, «Papua» New Guinea, Solomon Islands, Vanuatu, a
- `pensoft:mycokeys.123.161540` [UNINOMIAL] f plant leaves collected in Guizhou and «Hainan» provinces, which represent undescribed 
- `pensoft:zookeys.1232.141693` [UNINOMIAL] do BS, Guerrero RJ (2025) The ant genus «Nesomyrmex» Wheeler (Formicidae, Myrmicinae) from t
- `pensoft:mycokeys.126.174148` [UNINOMIAL] 025) Novel Helicotubeufia and Tubeufia («Tubeufiaceae», Tubeufiales) species from terrestrial 
- `pensoft:zookeys.1257.165617` [UNINOMIAL] 1865 (Anura, Ranidae) from northeastern «Yunnan», China
- `pensoft:bdj.12.e72511` [UNINOMIAL] Culicoides «Latreille» (Diptera, Ceratopogonidae) of Colombia:
- `pensoft:zookeys.1260.167263` [BINOMIAL] oni F (2025) A new reef-dwelling coral, «Pavona giannii» sp. nov. (Scleractinia, Agariciidae), w
- `pensoft:mycokeys.136.188385` [BINOMIAL] esh, orangeyellow to ash-gray when dry. «Gleba white» when young, mouse-gray when mature, cot
- `pensoft:phytokeys.252.134081` [BINOMIAL] Ojha R, Rai S, Schneider H (2025) «Typhonium morangense» (Araceae), a new species from the tropi
- `pensoft:zookeys.1276.183701` [UNINOMIAL] an. 1990; W.H. Ho leg.; Inside shell of «Dyakia» sp.; ZRC_DER_0000053. • 1 ♂; Along View
- `pensoft:zookeys.1283.169111` [UNINOMIAL] of Bermudamysis caribbaea sp. nov. from «Guadeloupe» is mainly based on segmental numbers of
- `pensoft:bdj.12.e115464` [UNINOMIAL] ries of spiders (Arachnida, Araneae) of «Macaronesia» III: dry habitats of Cabo Verde Archipe
- `pensoft:mycokeys.127.173361` [BINOMIAL]  and morphology reveal two new species, «Ophiocordyceps ramosa» sp. nov. (Ophiocordycipitaceae) and Lep
- `pensoft:zookeys.1264.140174` [BINOMIAL] r N, Dulias K, Wang J, Schwalb A (2025) «Heterocypris exodonta» sp. nov. (Ostracoda, Cyprididae), morph

## False negatives (30 of 2034 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] six clades and one singleton within the «Hyphodermella» core; three of these correspond to spec
- `pensoft:mycokeys.104.117872` [UNINOMIAL] t al. (2020) accommodated Cainiaceae in «Xylariomycetidae» family incertae sedis. However, Hyde et
- `pensoft:phytokeys.275.192014` [UNINOMIAL]  J.L. Contr., Gleadovia Gamble & Prain, «Kopsiopsis» (Beck) Beck, Mannagettaea Harry Sm., Or
- `pensoft:zookeys.1251.145353` [UNINOMIAL] ake and transferred it to the new genus «Eversmannia.» The distribution of Eversmannia is main
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum.» The morphology and multi-gene phylogene
- `pensoft:zookeys.1273.176856` [UNINOMIAL] tionships among the copepod families of «Harpacticoida», originally grouped these families into
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Bamboo («Bambusoideae»).
- `pensoft:bdj.12.e130385` [ABBREVIATED] cular markers has hampered the study of «D. mun»’s genetic diversity and population stru
- `pensoft:zookeys.1254.168429` [UNINOMIAL] w genus is placed in the banchine tribe «Atrophini».
- `pensoft:bdj.12.e132915` [UNINOMIAL] «APOMYRMINAE»
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Deer «mice», Peromyscus, thrive in diverse environm
- `pensoft:phytokeys.247.131353` [UNINOMIAL] d systematics of two Cocconeis species («Bacillariophyta») from Lake Baikal: Cocconeis baicalensi
- `pensoft:phytokeys.263.163351` [UNINOMIAL] miscellaneous notes on Dryopteris sect. «Splendentes» (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL] «Macadamia»-growing regions provide favorable habit
- `pensoft:zookeys.1293.199475` [UNINOMIAL] Although genetic divergence between the «zonata» population of E. dasytoides and E. qinl
- `pensoft:zookeys.1232.141693` [UNINOMIAL] The word «konina» means smooth and shiny in the Sikuani a
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Hainan Province, China. Thus, the genus «Helicotubeufia» now encapsulates four recognised specie
- `pensoft:zookeys.1257.165617` [ABBREVIATED]  a close phylogenetic relationship with «A. d. dafangensis» and is differentiated from the nominal 
- `pensoft:bdj.12.e72511` [UNINOMIAL] onidae comprises a large group of small «Diptera» represented worldwide by at least 6,206
- `pensoft:zookeys.1260.167263` [UNINOMIAL] «Pavona» species
- `pensoft:mycokeys.136.188385` [UNINOMIAL] asidiomata. In this study, a new genus, «Longipediperdon» gen. nov., and a new species, Longipedi
- `pensoft:phytokeys.252.134081` [UNINOMIAL] tribe Areae, belonging to the subfamily «Aroideae» (Zhao et al. 2023). The genus is widely
- `pensoft:zookeys.1276.183701` [UNINOMIAL] «Zoraptera» (commonly known as angel insects or gro
- `pensoft:zookeys.1283.169111` [UNINOMIAL] ersity. This also concerns the Mysidae («Crustacea»: Mysida) in the Caribbean sensu lato, h
- `pensoft:bdj.12.e115464` [TRINOMIAL] e Archipelago, to which the citation of «Devade cf. indistincta» is added after a survey in the Island o
- `pensoft:mycokeys.127.173361` [UNINOMIAL]  hepiali sp. nov. (Cordycipitaceae), in «Hypocreales» from China
- `pensoft:zookeys.1264.140174` [TRINOMIAL]  to specimens previously referred to as «Heterocypris aff. salina» by Vences et al. (2024) and as Heterocy
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lilium, a genus in the tribe «Lilieae» of the family Liliaceae, comprises herb
- `pensoft:bdj.12.e141640` [UNINOMIAL] der: Araneae; family: Pholcidae; genus: «Pholcus»; Location: country: China; stateProvinc
- `pensoft:zookeys.1223.138220` [UNINOMIAL] «Sandracottus» Sharp, 1882
