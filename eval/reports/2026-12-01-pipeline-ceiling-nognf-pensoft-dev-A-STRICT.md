# pipeline-ceiling-nognf on pensoft / dev (mode A, match STRICT)

Date: 2026-12-01

Documents: 100

Finder: pipeline 0.1.0-SNAPSHOT, config `1224131292d79ac8ef080c2b7c21f3cd9a4d6ac143805ba5eacf884da4e05ef9`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 5000 recorded false positives, 500 of 1138 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 25978 | 19924 | 1138 | 0.566 | 0.958 | 0.712 |
| &nbsp;&nbsp;block:ABSTRACT | 886 | 458 | 35 | 0.659 | 0.962 | 0.782 |
| &nbsp;&nbsp;block:CAPTION | 2084 | 933 | 86 | 0.691 | 0.960 | 0.804 |
| &nbsp;&nbsp;block:FOOTNOTE | 68 | 174 | 1 | 0.281 | 0.986 | 0.437 |
| &nbsp;&nbsp;block:HEADING | 786 | 544 | 14 | 0.591 | 0.983 | 0.738 |
| &nbsp;&nbsp;block:PARAGRAPH | 14129 | 14662 | 616 | 0.491 | 0.958 | 0.649 |
| &nbsp;&nbsp;block:TABLE_CELL | 7735 | 3081 | 379 | 0.715 | 0.953 | 0.817 |
| &nbsp;&nbsp;block:TITLE | 290 | 72 | 7 | 0.801 | 0.976 | 0.880 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7533 | 48 | 293 | 0.994 | 0.963 | 0.978 |
| &nbsp;&nbsp;kind:BINOMIAL | 6939 | 1283 | 57 | 0.844 | 0.992 | 0.912 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 103 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 337 | 49 | 79 | 0.873 | 0.810 | 0.840 |
| &nbsp;&nbsp;kind:UNINOMIAL | 11169 | 18441 | 709 | 0.377 | 0.940 | 0.538 |
| &nbsp;&nbsp;lang:en | 20057 | 16444 | 910 | 0.549 | 0.957 | 0.698 |
| &nbsp;&nbsp;lang:und | 5921 | 3480 | 228 | 0.630 | 0.963 | 0.762 |
| acts | 150 | 155 | 15 | 0.492 | 0.909 | 0.638 |
| contexts | 190 | 651 | 1106 | 0.226 | 0.147 | 0.178 |
| main subject | 220 | 390 | 21 | 0.361 | 0.913 | 0.517 |

Gold names inside a longer rejected candidate (absorbed): 0

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 20908 | 21509 | 0.972 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7030 | 7533 | 0.933 |
| &nbsp;&nbsp;kind:BINOMIAL | 6906 | 6909 | 1.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 337 | 337 | 1.000 |
| &nbsp;&nbsp;kind:UNINOMIAL | 6635 | 6730 | 0.986 |

## False positives (30 of 5000 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Corresponding author: «Margarita» Dueñas (mduenas@rjb.csic.es)
- `pensoft:mycokeys.104.117872` [UNINOMIAL] otongensis spp. nov. in Cainiaceae from «Yunnan», China
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Corresponding author: «Renata» Piwowarczyk (renata.piwowarczyk@ujk.edu
- `pensoft:zookeys.1251.145353` [UNINOMIAL] ger, 1871 (Lepidoptera, Uraniidae) from «China», with descriptions of three new species
- `pensoft:mycokeys.113.140932` [UNINOMIAL] omycota) in the Yunnan-Guizhou Plateau, «China»
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Academic editor: «Maria» Cristina Bruno
- `pensoft:zookeys.1195.115889` [UNINOMIAL] ptogenys (Hymenoptera, Formicidae) from «Hainan», China, with a key to the known Chinese
- `pensoft:zookeys.1217.125780` [UNINOMIAL] ea, Delphacidae, Tropidocephalini) from «China», with an updated checklist and key to s
- `pensoft:bdj.12.e130385` [UNINOMIAL] portant economic and ecological values. «The» absence of effective and reliable molec
- `pensoft:zookeys.1254.168429` [UNINOMIAL] ymenoptera, Ichneumonidae) from western «Amazonia»
- `pensoft:bdj.12.e132915` [UNINOMIAL] «The» production of species checklists is fun
- `pensoft:zookeys.1218.126535` [UNINOMIAL] «Deer» mice, Peromyscus, thrive in diverse env
- `pensoft:phytokeys.247.131353` [UNINOMIAL] Academic editor: Bing «Liu»
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Academic editor: «Blanca» León
- `pensoft:mycokeys.141.209886` [UNINOMIAL] microfungi associated with Macadamia in «China» and Thailand and their lignocellulitic 
- `pensoft:zookeys.1293.199475` [UNINOMIAL] lattodea, Corydioidea, Corydiidae) from «China», with notes on female genitalia
- `pensoft:zookeys.1219.134970` [UNINOMIAL] he dorsal- and anal-fin soft ray bases. «The» known range of the species includes Tai
- `pensoft:mycokeys.123.161540` [UNINOMIAL] th description of four new species from «China»
- `pensoft:zookeys.1232.141693` [UNINOMIAL] «The» ant genus Nesomyrmex Wheeler (Formicida
- `pensoft:mycokeys.126.174148` [UNINOMIAL] s) species from terrestrial habitats in «Hainan» Province, China
- `pensoft:zookeys.1257.165617` [UNINOMIAL] 1865 (Anura, Ranidae) from northeastern «Yunnan», China
- `pensoft:bdj.12.e72511` [UNINOMIAL] Culicoides «Latreille» (Diptera, Ceratopogonidae) of Colombia:
- `pensoft:mycokeys.128.172807` [UNINOMIAL] Academic editor: Zai-Wei «Ge»
- `pensoft:mycokeys.104.117872` [UNINOMIAL] is spp. nov. in Cainiaceae from Yunnan, «China»
- `pensoft:phytokeys.275.192014` [UNINOMIAL]  peculiar symbioses in the plant world. «In» particular, holoparasites from Orobanch
- `pensoft:zookeys.1251.145353` [UNINOMIAL] Corresponding author: Hui-Lin «Han» (hanhuilin@aliyun.com)
- `pensoft:mycokeys.113.140932` [UNINOMIAL] ulata (Xenasmataceae, Russulales), from «Yunnan» Province in China, are proposed, based 
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Academic editor: Maria «Cristina» Bruno
- `pensoft:zookeys.1195.115889` [UNINOMIAL]  (Hymenoptera, Formicidae) from Hainan, «China», with a key to the known Chinese specie
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Corresponding author: Xiang-Sheng «Chen» (chenxs3218@163.com)

## False negatives (30 of 1138 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] six clades and one singleton within the «Hyphodermella» core; three of these correspond to spec
- `pensoft:phytokeys.275.192014` [UNINOMIAL]  J.L. Contr., Gleadovia Gamble & Prain, «Kopsiopsis» (Beck) Beck, Mannagettaea Harry Sm., Or
- `pensoft:zookeys.1251.145353` [UNINOMIAL] ake and transferred it to the new genus «Eversmannia.» The distribution of Eversmannia is main
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum.» The morphology and multi-gene phylogene
- `pensoft:zookeys.1273.176856` [UNINOMIAL] tionships among the copepod families of «Harpacticoida», originally grouped these families into
- `pensoft:zookeys.1217.125780` [UNINOMIAL] es name is derived from the Latin word “«striola»”, referring to forewing with a dark bro
- `pensoft:bdj.12.e130385` [ABBREVIATED] cular markers has hampered the study of «D. mun»’s genetic diversity and population stru
- `pensoft:zookeys.1254.168429` [UNINOMIAL]  name is derived from the Spanish word “«selva»”, meaning rainforest in South America. 
- `pensoft:bdj.12.e132915` [UNINOMIAL] «APOMYRMINAE»
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Deer «mice», Peromyscus, thrive in diverse environm
- `pensoft:phytokeys.247.131353` [UNINOMIAL] s paper aims to typify the names of two «Cocconeis» taxa and to study their taxonomy and mo
- `pensoft:phytokeys.263.163351` [UNINOMIAL] form a small natural group (i.e., sect. «Splendentes») within the Dryopteris clade of this ge
- `pensoft:mycokeys.141.209886` [UNINOMIAL] «Macadamia»-growing regions provide favorable habit
- `pensoft:zookeys.1293.199475` [UNINOMIAL] Although genetic divergence between the «zonata» population of E. dasytoides and E. qinl
- `pensoft:zookeys.1232.141693` [UNINOMIAL] The word «konina» means smooth and shiny in the Sikuani a
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Hainan Province, China. Thus, the genus «Helicotubeufia» now encapsulates four recognised specie
- `pensoft:zookeys.1257.165617` [ABBREVIATED]  a close phylogenetic relationship with «A. d. dafangensis» and is differentiated from the nominal 
- `pensoft:bdj.12.e72511` [ABBREVIATED] «C. (Anilomyia) covagarciai» Ortiz, 1950 https://www.gbif.org/specie
- `pensoft:mycokeys.136.188385` [UNINOMIAL] «Longipediperdon» Xin Yang & C.L. Zhao gen. nov.
- `pensoft:zookeys.1276.183701` [UNINOMIAL] ra form a monophyletic clade within the «Polyneoptera» (Jarvis et al. 2005; Wipfler et al. 202
- `pensoft:zookeys.1283.169111` [ABBREVIATED] Iliffe (1986a) with some reservation as «H.» (Olivaemysis) aff. guitarti from sponge
- `pensoft:bdj.12.e115464` [TRINOMIAL] e Archipelago, to which the citation of «Devade cf. indistincta» is added after a survey in the Island o
- `pensoft:mycokeys.127.173361` [UNINOMIAL]  During the natural infection of hosts, «Ophiocordyceps» fungi, along with other fungal species,
- `pensoft:zookeys.1264.140174` [TRINOMIAL]  to specimens previously referred to as «Heterocypris aff. salina» by Vences et al. (2024) and as Heterocy
- `pensoft:zookeys.1223.138220` [TRINOMIAL] = «Sandracottus rotundus ab. reductus» Zimmermann, 1926
- `pensoft:zookeys.1293.201884` [UNINOMIAL] examination of many museum collections, «Nipponomyia» crane flies from the Korean Peninsula w
- `pensoft:zookeys.1204.123909` [ABBREVIATED] o subgenus Paradelius (Sculptomyriola): «P. (Sc.) extremiorientalis» (Belokobylskij, 1988), comb. nov.; P. (
- `pensoft:zookeys.1229.135950` [ABBREVIATED]  nov. (star), B. microps (circles), and «B. cf. microps» (diamond) on Java Island C Klapanunggal
- `pensoft:zookeys.1258.145290` [UNINOMIAL]  of Myotis from China with notes on the «siligorensis» species group (Chiroptera, Vespertilion
- `pensoft:zookeys.1230.141900` [ABBREVIATED] nis, Cerodontha (Butomomyza) eucaricis, «C. (Dizygomyza) luctuosa», C. (Icteromyza) geniculata, Chromatomy
