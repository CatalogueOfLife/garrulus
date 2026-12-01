# pipeline-ceiling on pensoft / dev (mode A, match STRICT)

Date: 2026-12-01

Documents: 100

Finder: pipeline 0.1.0-SNAPSHOT, config `053e82fb16fc31f0dc614ed819c2325e6aaa80ab3fe05657f601b8126dbb06bd`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 5000 recorded false positives, 500 of 824 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 26292 | 26489 | 824 | 0.498 | 0.970 | 0.658 |
| &nbsp;&nbsp;block:ABSTRACT | 895 | 557 | 26 | 0.616 | 0.972 | 0.754 |
| &nbsp;&nbsp;block:CAPTION | 2107 | 1460 | 63 | 0.591 | 0.971 | 0.735 |
| &nbsp;&nbsp;block:FOOTNOTE | 68 | 199 | 1 | 0.255 | 0.986 | 0.405 |
| &nbsp;&nbsp;block:HEADING | 790 | 1170 | 10 | 0.403 | 0.988 | 0.572 |
| &nbsp;&nbsp;block:PARAGRAPH | 14259 | 18646 | 486 | 0.433 | 0.967 | 0.598 |
| &nbsp;&nbsp;block:TABLE_CELL | 7882 | 4367 | 232 | 0.643 | 0.971 | 0.774 |
| &nbsp;&nbsp;block:TITLE | 291 | 90 | 6 | 0.764 | 0.980 | 0.858 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7692 | 50 | 134 | 0.994 | 0.983 | 0.988 |
| &nbsp;&nbsp;kind:BINOMIAL | 6943 | 1482 | 53 | 0.824 | 0.992 | 0.900 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 103 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 337 | 57 | 79 | 0.855 | 0.810 | 0.832 |
| &nbsp;&nbsp;kind:UNINOMIAL | 11320 | 24797 | 558 | 0.313 | 0.953 | 0.472 |
| &nbsp;&nbsp;lang:en | 20271 | 21367 | 696 | 0.487 | 0.967 | 0.648 |
| &nbsp;&nbsp;lang:und | 6021 | 5122 | 128 | 0.540 | 0.979 | 0.696 |
| acts | 149 | 170 | 16 | 0.467 | 0.903 | 0.616 |
| contexts | 190 | 652 | 1106 | 0.226 | 0.147 | 0.178 |
| main subject | 213 | 403 | 28 | 0.346 | 0.884 | 0.497 |

Gold names inside a longer rejected candidate (absorbed): 0

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 20836 | 21717 | 0.959 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7043 | 7692 | 0.916 |
| &nbsp;&nbsp;kind:BINOMIAL | 6776 | 6913 | 0.980 |
| &nbsp;&nbsp;kind:TRINOMIAL | 336 | 337 | 0.997 |
| &nbsp;&nbsp;kind:UNINOMIAL | 6681 | 6775 | 0.986 |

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
- `pensoft:bdj.12.e132915` [UNINOMIAL] «Overview» of myrmecological studies and a checkli
- `pensoft:zookeys.1218.126535` [UNINOMIAL] A «Taxonomic» Odyssey: An annotated checklist of Pero
- `pensoft:phytokeys.247.131353` [UNINOMIAL] Academic editor: Bing «Liu»
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Academic editor: «Blanca» León
- `pensoft:mycokeys.141.209886` [UNINOMIAL] microfungi associated with Macadamia in «China» and Thailand and their lignocellulitic 
- `pensoft:mycokeys.128.172807` [UNINOMIAL] Academic editor: Zai-Wei «Ge»
- `pensoft:mycokeys.104.117872` [UNINOMIAL] is spp. nov. in Cainiaceae from Yunnan, «China»
- `pensoft:phytokeys.275.192014` [UNINOMIAL]  peculiar symbioses in the plant world. «In» particular, holoparasites from Orobanch
- `pensoft:zookeys.1251.145353` [UNINOMIAL] Corresponding author: Hui-Lin «Han» (hanhuilin@aliyun.com)
- `pensoft:mycokeys.113.140932` [UNINOMIAL] ulata (Xenasmataceae, Russulales), from «Yunnan» Province in China, are proposed, based 
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Academic editor: Maria «Cristina» Bruno
- `pensoft:zookeys.1195.115889` [UNINOMIAL]  (Hymenoptera, Formicidae) from Hainan, «China», with a key to the known Chinese specie
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Corresponding author: Xiang-Sheng «Chen» (chenxs3218@163.com)
- `pensoft:bdj.12.e130385` [UNINOMIAL] and the genetic architecture of D. mun. «This» study aims to demonstrate an efficient 
- `pensoft:zookeys.1254.168429` [UNINOMIAL] cribed to accommodate A. selva sp. nov. «The» new genus was discovered from samples c
- `pensoft:bdj.12.e132915` [UNINOMIAL] «The» production of species checklists is fun
- `pensoft:zookeys.1218.126535` [UNINOMIAL] «Deer» mice, Peromyscus, thrive in diverse env
- `pensoft:phytokeys.247.131353` [UNINOMIAL] «The» study provides nomenclatural history, m
- `pensoft:phytokeys.263.163351` [UNINOMIAL] is, is described from northern Vietnam. «The» new species differs mainly in having br
- `pensoft:mycokeys.141.209886` [UNINOMIAL]  associated with Macadamia in China and «Thailand» and their lignocellulitic enzyme produc

## False negatives (30 of 824 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] six clades and one singleton within the «Hyphodermella» core; three of these correspond to spec
- `pensoft:phytokeys.275.192014` [UNINOMIAL]  J.L. Contr., Gleadovia Gamble & Prain, «Kopsiopsis» (Beck) Beck, Mannagettaea Harry Sm., Or
- `pensoft:zookeys.1251.145353` [UNINOMIAL] ake and transferred it to the new genus «Eversmannia.» The distribution of Eversmannia is main
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum.» The morphology and multi-gene phylogene
- `pensoft:zookeys.1273.176856` [ABBREVIATED] ipes (Thompson I. C. & Scott A., 1903), «S. longipes sensu» Por (1964), S. dissimilis (Fiers, 1982)
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Key to species of «Leptogenys» found in China based on the worker cast
- `pensoft:zookeys.1217.125780` [UNINOMIAL] es name is derived from the Latin word “«striola»”, referring to forewing with a dark bro
- `pensoft:bdj.12.e130385` [ABBREVIATED] cular markers has hampered the study of «D. mun»’s genetic diversity and population stru
- `pensoft:zookeys.1254.168429` [UNINOMIAL]  name is derived from the Spanish word “«selva»”, meaning rainforest in South America. 
- `pensoft:bdj.12.e132915` [TRINOMIAL] «Dorylus kohli indocili» s Santschi, 1933
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Deer «mice», Peromyscus, thrive in diverse environm
- `pensoft:phytokeys.247.131353` [UNINOMIAL] s paper aims to typify the names of two «Cocconeis» taxa and to study their taxonomy and mo
- `pensoft:phytokeys.263.163351` [UNINOMIAL]  Blume, Dryopsis Holttum & P.J.Edwards, «Nothoperanema» (Tagawa) Ching, Peranema D.Don, and Ste
- `pensoft:mycokeys.141.209886` [UNINOMIAL] «Macadamia»-growing regions provide favorable habit
- `pensoft:zookeys.1293.199475` [UNINOMIAL] Although genetic divergence between the «zonata» population of E. dasytoides and E. qinl
- `pensoft:zookeys.1232.141693` [UNINOMIAL] «Nesomyrmex» ants are small and live mostly on dead 
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Hainan Province, China. Thus, the genus «Helicotubeufia» now encapsulates four recognised specie
- `pensoft:zookeys.1257.165617` [ABBREVIATED]  a close phylogenetic relationship with «A. d. dafangensis» and is differentiated from the nominal 
- `pensoft:bdj.12.e72511` [ABBREVIATED] «C. (Hoffmania) hylas» Macfie, 1940 https://www.gbif.org/speci
- `pensoft:zookeys.1260.167263` [UNINOMIAL] ce. Despite the ecological relevance of «Pavona» corals, a taxonomic revision of the gen
- `pensoft:mycokeys.136.188385` [UNINOMIAL] ubglobose to obpyriform basidiomata and «Lycoperdon»-type capillitium. However, Lycoperdon p
- `pensoft:zookeys.1283.169111` [ABBREVIATED] Iliffe (1986a) with some reservation as «H.» (Olivaemysis) aff. guitarti from sponge
- `pensoft:bdj.12.e115464` [TRINOMIAL] e Archipelago, to which the citation of «Devade cf. indistincta» is added after a survey in the Island o
- `pensoft:mycokeys.127.173361` [UNINOMIAL]  During the natural infection of hosts, «Ophiocordyceps» fungi, along with other fungal species,
- `pensoft:zookeys.1264.140174` [TRINOMIAL]  to specimens previously referred to as «Heterocypris aff. salina» by Vences et al. (2024) and as Heterocy
- `pensoft:zookeys.1223.138220` [TRINOMIAL] = «Sandracottus rotundus ab. reductus» Zimmermann, 1926
- `pensoft:zookeys.1293.201884` [UNINOMIAL] examination of many museum collections, «Nipponomyia» crane flies from the Korean Peninsula w
- `pensoft:zookeys.1204.123909` [ABBREVIATED] «P.» (S.) ussuriensis Belokobylskij, 1988
- `pensoft:zookeys.1229.135950` [UNINOMIAL] ncluded by Rainboth (1996) in the genus «Systomus» per his definition. Despite using the d
- `pensoft:zookeys.1258.145290` [UNINOMIAL]  of Myotis from China with notes on the «siligorensis» species group (Chiroptera, Vespertilion
