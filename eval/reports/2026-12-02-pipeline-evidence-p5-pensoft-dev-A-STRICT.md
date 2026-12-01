# pipeline-evidence-p5 on pensoft / dev (mode A, match STRICT)

Date: 2026-12-02

Documents: 100

Finder: pipeline 0.1.0-SNAPSHOT, config `2d645abfa2d3c48f48dc2ca7288dc33eeae7175fb9e65c9da80119708ed14987`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 2203 recorded false positives, 500 of 1015 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 26101 | 2203 | 1015 | 0.922 | 0.963 | 0.942 |
| &nbsp;&nbsp;block:ABSTRACT | 899 | 31 | 22 | 0.967 | 0.976 | 0.971 |
| &nbsp;&nbsp;block:CAPTION | 2106 | 153 | 64 | 0.932 | 0.971 | 0.951 |
| &nbsp;&nbsp;block:FOOTNOTE | 68 | 5 | 1 | 0.932 | 0.986 | 0.958 |
| &nbsp;&nbsp;block:HEADING | 791 | 14 | 9 | 0.983 | 0.989 | 0.986 |
| &nbsp;&nbsp;block:PARAGRAPH | 14122 | 1324 | 623 | 0.914 | 0.958 | 0.936 |
| &nbsp;&nbsp;block:TABLE_CELL | 7829 | 658 | 285 | 0.922 | 0.965 | 0.943 |
| &nbsp;&nbsp;block:TITLE | 286 | 18 | 11 | 0.941 | 0.963 | 0.952 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7696 | 47 | 130 | 0.994 | 0.983 | 0.989 |
| &nbsp;&nbsp;kind:BINOMIAL | 6931 | 512 | 65 | 0.931 | 0.991 | 0.960 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 31 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 399 | 36 | 17 | 0.917 | 0.959 | 0.938 |
| &nbsp;&nbsp;kind:UNINOMIAL | 11075 | 1577 | 803 | 0.875 | 0.932 | 0.903 |
| &nbsp;&nbsp;lang:en | 20101 | 1580 | 866 | 0.927 | 0.959 | 0.943 |
| &nbsp;&nbsp;lang:und | 6000 | 623 | 149 | 0.906 | 0.976 | 0.940 |
| acts | 156 | 152 | 9 | 0.506 | 0.945 | 0.660 |
| contexts | 190 | 472 | 1106 | 0.287 | 0.147 | 0.194 |
| main subject | 222 | 338 | 19 | 0.396 | 0.921 | 0.554 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 206

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 20862 | 21637 | 0.964 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7017 | 7696 | 0.912 |
| &nbsp;&nbsp;kind:BINOMIAL | 6896 | 6901 | 0.999 |
| &nbsp;&nbsp;kind:TRINOMIAL | 396 | 399 | 0.992 |
| &nbsp;&nbsp;kind:UNINOMIAL | 6553 | 6641 | 0.987 |

## False positives (30 of 2203 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] six clades and one singleton within the «Hyphodermella core»; three of these correspond to species a
- `pensoft:mycokeys.104.117872` [UNINOMIAL] otongensis spp. nov. in Cainiaceae from «Yunnan», China
- `pensoft:phytokeys.275.192014` [UNINOMIAL] s, 2005–2025, and partially assisted by «Karolina» (Ruraż) Wiśniewska, Alexander Fateryga,
- `pensoft:zookeys.1251.145353` [UNINOMIAL]  (2025) A taxonomic review of the genus «Eversmannia» Staudinger, 1871 (Lepidoptera, Uraniida
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum». The morphology and multi-gene phylogen
- `pensoft:zookeys.1273.176856` [UNINOMIAL] R00259503) dissected on fifteen slides. «Paratypes» • 1♂ (MABIK CR00259504) dissected on te
- `pensoft:zookeys.1195.115889` [UNINOMIAL] ptogenys (Hymenoptera, Formicidae) from «Hainan», China, with a key to the known Chinese
- `pensoft:zookeys.1217.125780` [UNINOMIAL] S (2024) Three new species of the genus «Bambusiphaga» Huang & Ding, 1979 (Hemiptera, Fulgoroi
- `pensoft:bdj.12.e130385` [UNINOMIAL] other endangered species worldwide. The «Illumina» HiSeq™ 4000 sequencing technology was a
- `pensoft:zookeys.1254.168429` [UNINOMIAL] ymenoptera, Ichneumonidae) from western «Amazonia»
- `pensoft:bdj.12.e132915` [INFRAGENERIC]  the CASC collected by Torti in 1995 in «Epulu (Ituri)», with 178 specimens and those present a
- `pensoft:zookeys.1218.126535` [UNINOMIAL] omic Odyssey: An annotated checklist of «Peromyscus» (Cricetidae, Rodentia) in Honduras. Zoo
- `pensoft:phytokeys.247.131353` [UNINOMIAL] 24) Nomenclature and systematics of two «Cocconeis» species (Bacillariophyta) from Lake Bai
- `pensoft:phytokeys.263.163351` [INFRAGENERIC] rn Vietnam, with miscellaneous notes on «Dryopteris sect. Splendentes» (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL]  of saprobic microfungi associated with «Macadamia» in China and Thailand and their lignoce
- `pensoft:zookeys.1293.199475` [UNINOMIAL] -Q, Che Y-L (2026) Three new species of «Eucorydia» Hebard, 1929 (Blattodea, Corydioidea, C
- `pensoft:zookeys.1219.134970` [UNINOMIAL] es, Micronesia, Indonesia, Timor-Leste, «Papua» New Guinea, Solomon Islands, Vanuatu, a
- `pensoft:mycokeys.123.161540` [UNINOMIAL] f plant leaves collected in Guizhou and «Hainan» provinces, which represent undescribed 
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
- `pensoft:mycokeys.127.173361` [BINOMIAL]  During the natural infection of hosts, «Ophiocordyceps fungi», along with other fungal species, form 
- `pensoft:zookeys.1264.140174` [BINOMIAL] r N, Dulias K, Wang J, Schwalb A (2025) «Heterocypris exodonta» sp. nov. (Ostracoda, Cyprididae), morph

## False negatives (30 of 1015 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] six clades and one singleton within the «Hyphodermella» core; three of these correspond to spec
- `pensoft:phytokeys.275.192014` [UNINOMIAL]  J.L. Contr., Gleadovia Gamble & Prain, «Kopsiopsis» (Beck) Beck, Mannagettaea Harry Sm., Or
- `pensoft:zookeys.1251.145353` [UNINOMIAL] ake and transferred it to the new genus «Eversmannia.» The distribution of Eversmannia is main
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum.» The morphology and multi-gene phylogene
- `pensoft:zookeys.1273.176856` [UNINOMIAL] tionships among the copepod families of «Harpacticoida», originally grouped these families into
- `pensoft:zookeys.1217.125780` [UNINOMIAL] es name is derived from the Latin word “«striola»”, referring to forewing with a dark bro
- `pensoft:bdj.12.e130385` [ABBREVIATED] cular markers has hampered the study of «D. mun»’s genetic diversity and population stru
- `pensoft:zookeys.1254.168429` [UNINOMIAL]  name is derived from the Spanish word “«selva»”, meaning rainforest in South America. 
- `pensoft:bdj.12.e132915` [TRINOMIAL] «Dorylus kohli indocili» s Santschi, 1933
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Deer «mice», Peromyscus, thrive in diverse environm
- `pensoft:phytokeys.247.131353` [ABBREVIATED] sis, C. placentula var. baikalensis and «C. nanoburyatica», are known for the lake (Skvortzow and 
- `pensoft:phytokeys.263.163351` [UNINOMIAL] rn Vietnam, with miscellaneous notes on «Dryopteris» sect. Splendentes (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL] «Macadamia»-growing regions provide favorable habit
- `pensoft:zookeys.1293.199475` [UNINOMIAL] Although genetic divergence between the «zonata» population of E. dasytoides and E. qinl
- `pensoft:zookeys.1232.141693` [UNINOMIAL] The word «konina» means smooth and shiny in the Sikuani a
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Hainan Province, China. Thus, the genus «Helicotubeufia» now encapsulates four recognised specie
- `pensoft:zookeys.1257.165617` [ABBREVIATED]  a close phylogenetic relationship with «A. d. dafangensis» and is differentiated from the nominal 
- `pensoft:bdj.12.e72511` [UNINOMIAL] «Forcipomyia» (Lasiohelea) Kieffer, 1921
- `pensoft:mycokeys.136.188385` [BINOMIAL] «Longipediperdon spineum» Xin Yang & C.L. Zhao.
- `pensoft:zookeys.1276.183701` [UNINOMIAL] ra form a monophyletic clade within the «Polyneoptera» (Jarvis et al. 2005; Wipfler et al. 202
- `pensoft:zookeys.1283.169111` [UNINOMIAL] ersity. This also concerns the Mysidae («Crustacea»: Mysida) in the Caribbean sensu lato, h
- `pensoft:bdj.12.e115464` [UNINOMIAL] land of Santo Antão. African species of «Prodidomus» do not have recent revisions available.
- `pensoft:mycokeys.127.173361` [UNINOMIAL]  During the natural infection of hosts, «Ophiocordyceps» fungi, along with other fungal species,
- `pensoft:zookeys.1264.140174` [ABBREVIATED] «H.» sp.
- `pensoft:zookeys.1223.138220` [TRINOMIAL] = «Sandracottus rotundus ab. reductus» Zimmermann, 1926
- `pensoft:zookeys.1293.201884` [UNINOMIAL] examination of many museum collections, «Nipponomyia» crane flies from the Korean Peninsula w
- `pensoft:zookeys.1204.123909` [ABBREVIATED] «P.» (S.) ussuriensis Belokobylskij, 1988
- `pensoft:zookeys.1201.123141` [UNINOMIAL] «Pectapalcohrus»
- `pensoft:zookeys.1229.135950` [UNINOMIAL] The specific epithet «klapanunggalensis» is derived from the type locality, the 
- `pensoft:zookeys.1258.145290` [UNINOMIAL]  of Myotis from China with notes on the «siligorensis» species group (Chiroptera, Vespertilion
