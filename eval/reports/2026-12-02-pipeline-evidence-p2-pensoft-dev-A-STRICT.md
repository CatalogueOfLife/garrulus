# pipeline-evidence-p2 on pensoft / dev (mode A, match STRICT)

Date: 2026-12-02

Documents: 100

Finder: pipeline 0.1.0-SNAPSHOT, config `95efb22c01cd207aeea040bcb76d64e00f0f7155130cf4bfb25f52d8bf4878c9`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1807 recorded false positives, 500 of 1517 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 25599 | 1807 | 1517 | 0.934 | 0.944 | 0.939 |
| &nbsp;&nbsp;block:ABSTRACT | 888 | 23 | 33 | 0.975 | 0.964 | 0.969 |
| &nbsp;&nbsp;block:CAPTION | 2072 | 102 | 98 | 0.953 | 0.955 | 0.954 |
| &nbsp;&nbsp;block:FOOTNOTE | 68 | 6 | 1 | 0.919 | 0.986 | 0.951 |
| &nbsp;&nbsp;block:HEADING | 789 | 12 | 11 | 0.985 | 0.986 | 0.986 |
| &nbsp;&nbsp;block:PARAGRAPH | 13923 | 1061 | 822 | 0.929 | 0.944 | 0.937 |
| &nbsp;&nbsp;block:TABLE_CELL | 7574 | 589 | 540 | 0.928 | 0.933 | 0.931 |
| &nbsp;&nbsp;block:TITLE | 285 | 14 | 12 | 0.953 | 0.960 | 0.956 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7499 | 39 | 327 | 0.995 | 0.958 | 0.976 |
| &nbsp;&nbsp;kind:BINOMIAL | 6892 | 496 | 104 | 0.933 | 0.985 | 0.958 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 20 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 399 | 36 | 17 | 0.917 | 0.959 | 0.938 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10809 | 1216 | 1069 | 0.899 | 0.910 | 0.904 |
| &nbsp;&nbsp;lang:en | 19698 | 1207 | 1269 | 0.942 | 0.939 | 0.941 |
| &nbsp;&nbsp;lang:und | 5901 | 600 | 248 | 0.908 | 0.960 | 0.933 |
| acts | 156 | 129 | 9 | 0.547 | 0.945 | 0.693 |
| contexts | 190 | 471 | 1106 | 0.287 | 0.147 | 0.194 |
| main subject | 222 | 308 | 19 | 0.419 | 0.921 | 0.576 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 212

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 20756 | 21361 | 0.972 |
| &nbsp;&nbsp;kind:ABBREVIATED | 6984 | 7499 | 0.931 |
| &nbsp;&nbsp;kind:BINOMIAL | 6859 | 6862 | 1.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 396 | 399 | 0.992 |
| &nbsp;&nbsp;kind:UNINOMIAL | 6517 | 6601 | 0.987 |

## False positives (30 of 1807 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL]  phylogenetic analyses of the ITS, LSU, «RPB»1, and RPB2 regions. The results of the 
- `pensoft:mycokeys.104.117872` [UNINOMIAL] otongensis spp. nov. in Cainiaceae from «Yunnan», China
- `pensoft:phytokeys.275.192014` [UNINOMIAL] arczyk et al. 2021a). Namely, clade III «Orobancheae» Lam. & DC. includes: Aphyllon Mitch., B
- `pensoft:zookeys.1251.145353` [UNINOMIAL]  (2025) A taxonomic review of the genus «Eversmannia» Staudinger, 1871 (Lepidoptera, Uraniida
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum». The morphology and multi-gene phylogen
- `pensoft:zookeys.1273.176856` [ABBREVIATED] ipes (Thompson I. C. & Scott A., 1903), «S. longipes» sensu Por (1964), S. dissimilis (Fiers,
- `pensoft:zookeys.1195.115889` [UNINOMIAL] (2024) Two new ant species of the genus «Leptogenys» (Hymenoptera, Formicidae) from Hainan, 
- `pensoft:zookeys.1217.125780` [UNINOMIAL] S (2024) Three new species of the genus «Bambusiphaga» Huang & Ding, 1979 (Hemiptera, Fulgoroi
- `pensoft:bdj.12.e130385` [UNINOMIAL] xpected heterozygosities, respectively; «FIS»: inbreeding coefficient; The individual
- `pensoft:zookeys.1254.168429` [UNINOMIAL] ymenoptera, Ichneumonidae) from western «Amazonia»
- `pensoft:bdj.12.e132915` [BINOMIAL] «Dorylus kohli» indocili s Santschi, 1933
- `pensoft:zookeys.1218.126535` [UNINOMIAL] omic Odyssey: An annotated checklist of «Peromyscus» (Cricetidae, Rodentia) in Honduras. Zoo
- `pensoft:phytokeys.247.131353` [UNINOMIAL] 24) Nomenclature and systematics of two «Cocconeis» species (Bacillariophyta) from Lake Bai
- `pensoft:phytokeys.263.163351` [INFRAGENERIC] rn Vietnam, with miscellaneous notes on «Dryopteris sect. Splendentes» (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL]  of saprobic microfungi associated with «Macadamia» in China and Thailand and their lignoce
- `pensoft:zookeys.1293.199475` [UNINOMIAL] nomic approach combining morphology and «COI» sequences, with ASAP and GMYC methods: 
- `pensoft:zookeys.1219.134970` [BINOMIAL] o K, Motomura H (2024) Redescription of «Parascorpaena moultoni» (Whitley, 1961) (Actinopterygii, Scorpa
- `pensoft:mycokeys.123.161540` [UNINOMIAL] d taxa. Based on multi-locus (ITS, LSU, «TEF»1, and RBP1) and single-locus (ITS) phyl
- `pensoft:zookeys.1232.141693` [UNINOMIAL] do BS, Guerrero RJ (2025) The ant genus «Nesomyrmex» Wheeler (Formicidae, Myrmicinae) from t
- `pensoft:mycokeys.126.174148` [UNINOMIAL] o N-N, Qiu N, Zhou M, Ma J (2025) Novel «Helicotubeufia» and Tubeufia (Tubeufiaceae, Tubeufiales
- `pensoft:zookeys.1257.165617` [UNINOMIAL] 1865 (Anura, Ranidae) from northeastern «Yunnan», China
- `pensoft:bdj.12.e72511` [UNINOMIAL] Culicoides «Latreille» (Diptera, Ceratopogonidae) of Colombia:
- `pensoft:zookeys.1260.167263` [BINOMIAL] ary septa are longer and more numerous. «In vivo», the new species is distinguished by fu
- `pensoft:mycokeys.136.188385` [UNINOMIAL] phs were focus-stacked and merged using «Helicon» Focus Pro 7.7.5 software. Specimens wer
- `pensoft:phytokeys.252.134081` [BINOMIAL] Ojha R, Rai S, Schneider H (2025) «Typhonium morangense» (Araceae), a new species from the tropi
- `pensoft:zookeys.1276.183701` [UNINOMIAL]  on a single male specimen collected at «Kuala» Lumpur, Peninsular Malaysia. He also tr
- `pensoft:zookeys.1283.169111` [UNINOMIAL] ry, taxonomy and keys to the species of «Mysidae» (Crustacea, Mysida) from marine caves o
- `pensoft:bdj.12.e115464` [UNINOMIAL] ries of spiders (Arachnida, Araneae) of «Macaronesia» III: dry habitats of Cabo Verde Archipe
- `pensoft:mycokeys.127.173361` [BINOMIAL]  and morphology reveal two new species, «Ophiocordyceps ramosa» sp. nov. (Ophiocordycipitaceae) and Lep
- `pensoft:zookeys.1264.140174` [BINOMIAL] r N, Dulias K, Wang J, Schwalb A (2025) «Heterocypris exodonta» sp. nov. (Ostracoda, Cyprididae), morph

## False negatives (30 of 1517 recorded)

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
- `pensoft:phytokeys.247.131353` [ABBREVIATED] sis, C. placentula var. baikalensis and «C. nanoburyatica», are known for the lake (Skvortzow and 
- `pensoft:phytokeys.263.163351` [UNINOMIAL] rn Vietnam, with miscellaneous notes on «Dryopteris» sect. Splendentes (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL] «Macadamia»-growing regions provide favorable habit
- `pensoft:zookeys.1293.199475` [UNINOMIAL] Although genetic divergence between the «zonata» population of E. dasytoides and E. qinl
- `pensoft:zookeys.1232.141693` [UNINOMIAL] The word «konina» means smooth and shiny in the Sikuani a
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Hainan Province, China. Thus, the genus «Helicotubeufia» now encapsulates four recognised specie
- `pensoft:zookeys.1257.165617` [ABBREVIATED]  a close phylogenetic relationship with «A. d. dafangensis» and is differentiated from the nominal 
- `pensoft:bdj.12.e72511` [ABBREVIATED] «C. (Anilomyia) covagarciai» Ortiz, 1950 https://www.gbif.org/specie
- `pensoft:mycokeys.136.188385` [BINOMIAL] nd molecular evidence. Morphologically, «Longipediperdon spineum» is distinguished by an exoperidium with
- `pensoft:phytokeys.252.134081` [UNINOMIAL] tribe Areae, belonging to the subfamily «Aroideae» (Zhao et al. 2023). The genus is widely
- `pensoft:zookeys.1276.183701` [UNINOMIAL] «Dermaptera» is a polyneopteran insect order with mo
- `pensoft:zookeys.1283.169111` [UNINOMIAL] omy and keys to the species of Mysidae («Crustacea», Mysida) from marine caves of the Carib
- `pensoft:bdj.12.e115464` [UNINOMIAL] land of Santo Antão. African species of «Prodidomus» do not have recent revisions available.
- `pensoft:mycokeys.127.173361` [UNINOMIAL]  During the natural infection of hosts, «Ophiocordyceps» fungi, along with other fungal species,
- `pensoft:zookeys.1264.140174` [ABBREVIATED] «H.» sp.
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lilium, a genus in the tribe «Lilieae» of the family Liliaceae, comprises herb
- `pensoft:zookeys.1223.138220` [TRINOMIAL] = «Sandracottus rotundus ab. reductus» Zimmermann, 1926
- `pensoft:zookeys.1293.201884` [UNINOMIAL] examination of many museum collections, «Nipponomyia» crane flies from the Korean Peninsula w
- `pensoft:zookeys.1204.123909` [ABBREVIATED] o subgenus Paradelius (Sculptomyriola): «P. (Sc.) extremiorientalis» (Belokobylskij, 1988), comb. nov.; P. (
