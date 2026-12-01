# pipeline-evidence-p5t on pensoft / dev (mode A, match STRICT)

Date: 2026-12-02

Documents: 100

Finder: pipeline 0.1.0-SNAPSHOT, config `4ebbc6d7ae9103079996fcf539f0a2dc7594e760919030f4a2dd68df33c573b3`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1265 recorded false positives, 500 of 1410 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 25706 | 1265 | 1410 | 0.953 | 0.948 | 0.951 |
| &nbsp;&nbsp;block:ABSTRACT | 899 | 13 | 22 | 0.986 | 0.976 | 0.981 |
| &nbsp;&nbsp;block:CAPTION | 2081 | 57 | 89 | 0.973 | 0.959 | 0.966 |
| &nbsp;&nbsp;block:FOOTNOTE | 68 | 5 | 1 | 0.932 | 0.986 | 0.958 |
| &nbsp;&nbsp;block:HEADING | 788 | 11 | 12 | 0.986 | 0.985 | 0.986 |
| &nbsp;&nbsp;block:PARAGRAPH | 13925 | 683 | 820 | 0.953 | 0.944 | 0.949 |
| &nbsp;&nbsp;block:TABLE_CELL | 7664 | 486 | 450 | 0.940 | 0.945 | 0.942 |
| &nbsp;&nbsp;block:TITLE | 281 | 10 | 16 | 0.966 | 0.946 | 0.956 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7657 | 47 | 169 | 0.994 | 0.978 | 0.986 |
| &nbsp;&nbsp;kind:BINOMIAL | 6889 | 455 | 107 | 0.938 | 0.985 | 0.961 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 17 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 392 | 35 | 24 | 0.918 | 0.942 | 0.930 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10768 | 711 | 1110 | 0.938 | 0.907 | 0.922 |
| &nbsp;&nbsp;lang:en | 19739 | 718 | 1228 | 0.965 | 0.941 | 0.953 |
| &nbsp;&nbsp;lang:und | 5967 | 547 | 182 | 0.916 | 0.970 | 0.942 |
| acts | 156 | 152 | 9 | 0.506 | 0.945 | 0.660 |
| contexts | 190 | 470 | 1106 | 0.288 | 0.147 | 0.194 |
| main subject | 222 | 325 | 19 | 0.406 | 0.921 | 0.563 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 206

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 20706 | 21466 | 0.965 |
| &nbsp;&nbsp;kind:ABBREVIATED | 6981 | 7657 | 0.912 |
| &nbsp;&nbsp;kind:BINOMIAL | 6854 | 6859 | 0.999 |
| &nbsp;&nbsp;kind:TRINOMIAL | 389 | 392 | 0.992 |
| &nbsp;&nbsp;kind:UNINOMIAL | 6482 | 6558 | 0.988 |

## False positives (30 of 1265 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Telleria MT (2026) Revisiting the genus «Hyphodermella» (Basidiomycota, Polyporales) with descr
- `pensoft:mycokeys.104.117872` [BINOMIAL] , Al-Rejaie S, Tanaka K, Dai D-Q (2024) «Paramphibambusa bambusicola» gen. et. sp. nov., Arecophila xishuangb
- `pensoft:phytokeys.275.192014` [UNINOMIAL] arczyk et al. 2021a). Namely, clade III «Orobancheae» Lam. & DC. includes: Aphyllon Mitch., B
- `pensoft:zookeys.1251.145353` [UNINOMIAL]  (2025) A taxonomic review of the genus «Eversmannia» Staudinger, 1871 (Lepidoptera, Uraniida
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum». The morphology and multi-gene phylogen
- `pensoft:zookeys.1273.176856` [ABBREVIATED] ipes (Thompson I. C. & Scott A., 1903), «S. longipes» sensu Por (1964), S. dissimilis (Fiers,
- `pensoft:zookeys.1195.115889` [UNINOMIAL] (2024) Two new ant species of the genus «Leptogenys» (Hymenoptera, Formicidae) from Hainan, 
- `pensoft:zookeys.1217.125780` [UNINOMIAL] S (2024) Three new species of the genus «Bambusiphaga» Huang & Ding, 1979 (Hemiptera, Fulgoroi
- `pensoft:bdj.12.e130385` [UNINOMIAL] other endangered species worldwide. The «Illumina» HiSeq™ 4000 sequencing technology was a
- `pensoft:zookeys.1254.168429` [UNINOMIAL] ymenoptera, Ichneumonidae) from western «Amazonia»
- `pensoft:bdj.12.e132915` [BINOMIAL] «Dorylus kohli» indocili s Santschi, 1933
- `pensoft:zookeys.1218.126535` [UNINOMIAL] omic Odyssey: An annotated checklist of «Peromyscus» (Cricetidae, Rodentia) in Honduras. Zoo
- `pensoft:phytokeys.247.131353` [UNINOMIAL] 24) Nomenclature and systematics of two «Cocconeis» species (Bacillariophyta) from Lake Bai
- `pensoft:phytokeys.263.163351` [INFRAGENERIC] rn Vietnam, with miscellaneous notes on «Dryopteris sect. Splendentes» (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL]  of saprobic microfungi associated with «Macadamia» in China and Thailand and their lignoce
- `pensoft:zookeys.1293.199475` [UNINOMIAL] -Q, Che Y-L (2026) Three new species of «Eucorydia» Hebard, 1929 (Blattodea, Corydioidea, C
- `pensoft:zookeys.1219.134970` [BINOMIAL] o K, Motomura H (2024) Redescription of «Parascorpaena moultoni» (Whitley, 1961) (Actinopterygii, Scorpa
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Y, Niu Q-H, Hui F-L (2025) Phylogeny of «Phyllozyma» (Spiculogloeaceae, Spiculogloeales) wit
- `pensoft:zookeys.1232.141693` [UNINOMIAL] do BS, Guerrero RJ (2025) The ant genus «Nesomyrmex» Wheeler (Formicidae, Myrmicinae) from t
- `pensoft:mycokeys.126.174148` [UNINOMIAL] o N-N, Qiu N, Zhou M, Ma J (2025) Novel «Helicotubeufia» and Tubeufia (Tubeufiaceae, Tubeufiales
- `pensoft:zookeys.1257.165617` [UNINOMIAL] ed evidence reveals a new subspecies of «Amolops» Cope, 1865 (Anura, Ranidae) from northe
- `pensoft:bdj.12.e72511` [UNINOMIAL]  the neotropics is the Oropouche virus («Negarnaviricota», Bunyaviridae), whose main vector is Cu
- `pensoft:zookeys.1260.167263` [BINOMIAL] ary septa are longer and more numerous. «In vivo», the new species is distinguished by fu
- `pensoft:mycokeys.136.188385` [UNINOMIAL] phs were focus-stacked and merged using «Helicon» Focus Pro 7.7.5 software. Specimens wer
- `pensoft:phytokeys.252.134081` [BINOMIAL] Ojha R, Rai S, Schneider H (2025) «Typhonium morangense» (Araceae), a new species from the tropi
- `pensoft:zookeys.1276.183701` [UNINOMIAL]  on a single male specimen collected at «Kuala» Lumpur, Peninsular Malaysia. He also tr
- `pensoft:zookeys.1283.169111` [UNINOMIAL] ry, taxonomy and keys to the species of «Mysidae» (Crustacea, Mysida) from marine caves o
- `pensoft:bdj.12.e115464` [UNINOMIAL] ries of spiders (Arachnida, Araneae) of «Macaronesia» III: dry habitats of Cabo Verde Archipe
- `pensoft:mycokeys.127.173361` [BINOMIAL]  and morphology reveal two new species, «Ophiocordyceps ramosa» sp. nov. (Ophiocordycipitaceae) and Lep
- `pensoft:zookeys.1264.140174` [BINOMIAL] r N, Dulias K, Wang J, Schwalb A (2025) «Heterocypris exodonta» sp. nov. (Ostracoda, Cyprididae), morph

## False negatives (30 of 1410 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] six clades and one singleton within the «Hyphodermella» core; three of these correspond to spec
- `pensoft:phytokeys.275.192014` [UNINOMIAL]  J.L. Contr., Gleadovia Gamble & Prain, «Kopsiopsis» (Beck) Beck, Mannagettaea Harry Sm., Or
- `pensoft:zookeys.1251.145353` [UNINOMIAL] ake and transferred it to the new genus «Eversmannia.» The distribution of Eversmannia is main
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum.» The morphology and multi-gene phylogene
- `pensoft:zookeys.1273.176856` [UNINOMIAL] tionships among the copepod families of «Harpacticoida», originally grouped these families into
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Bamboo («Bambusoideae»).
- `pensoft:bdj.12.e130385` [ABBREVIATED] cular markers has hampered the study of «D. mun»’s genetic diversity and population stru
- `pensoft:zookeys.1254.168429` [UNINOMIAL] w genus is placed in the banchine tribe «Atrophini».
- `pensoft:bdj.12.e132915` [UNINOMIAL] «APOMYRMINAE»
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Deer «mice», Peromyscus, thrive in diverse environm
- `pensoft:phytokeys.247.131353` [ABBREVIATED] sis, C. placentula var. baikalensis and «C. nanoburyatica», are known for the lake (Skvortzow and 
- `pensoft:phytokeys.263.163351` [UNINOMIAL] rn Vietnam, with miscellaneous notes on «Dryopteris» sect. Splendentes (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL] «Macadamia»-growing regions provide favorable habit
- `pensoft:zookeys.1293.199475` [UNINOMIAL] Although genetic divergence between the «zonata» population of E. dasytoides and E. qinl
- `pensoft:zookeys.1232.141693` [UNINOMIAL] The word «konina» means smooth and shiny in the Sikuani a
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Hainan Province, China. Thus, the genus «Helicotubeufia» now encapsulates four recognised specie
- `pensoft:zookeys.1257.165617` [ABBREVIATED]  a close phylogenetic relationship with «A. d. dafangensis» and is differentiated from the nominal 
- `pensoft:bdj.12.e72511` [UNINOMIAL] n and quantification of ceratopogonids («Diptera», Ceratopogonidae) from the collection o
- `pensoft:zookeys.1260.167263` [UNINOMIAL] lynn et al. 2017; Berumen et al. 2019). «Pavona» corals are zooxanthellate reef-builders
- `pensoft:mycokeys.136.188385` [UNINOMIAL] «Fungi», encompassing mushrooms, molds, lichens
- `pensoft:phytokeys.252.134081` [UNINOMIAL] tribe Areae, belonging to the subfamily «Aroideae» (Zhao et al. 2023). The genus is widely
- `pensoft:zookeys.1276.183701` [UNINOMIAL] «Dermaptera» is a polyneopteran insect order with mo
- `pensoft:zookeys.1283.169111` [UNINOMIAL] omy and keys to the species of Mysidae («Crustacea», Mysida) from marine caves of the Carib
- `pensoft:bdj.12.e115464` [UNINOMIAL] land of Santo Antão. African species of «Prodidomus» do not have recent revisions available.
- `pensoft:mycokeys.127.173361` [UNINOMIAL]  During the natural infection of hosts, «Ophiocordyceps» fungi, along with other fungal species,
- `pensoft:zookeys.1264.140174` [ABBREVIATED] «H.» sp.
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lilium, a genus in the tribe «Lilieae» of the family Liliaceae, comprises herb
- `pensoft:zookeys.1223.138220` [TRINOMIAL] = «Sandracottus rotundus ab. reductus» Zimmermann, 1926
- `pensoft:zookeys.1293.201884` [UNINOMIAL] examination of many museum collections, «Nipponomyia» crane flies from the Korean Peninsula w
- `pensoft:zookeys.1204.123909` [ABBREVIATED] «P.» (S.) ussuriensis Belokobylskij, 1988
