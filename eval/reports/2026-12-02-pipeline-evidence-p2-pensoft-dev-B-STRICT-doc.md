# pipeline-evidence-p2 on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `95efb22c01cd207aeea040bcb76d64e00f0f7155130cf4bfb25f52d8bf4878c9`, dictionary `316691`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 1117 recorded false positives, 500 of 1087 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6642 | 1117 | 1087 | 0.856 | 0.859 | 0.858 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1360 | 336 | 398 | 0.802 | 0.774 | 0.787 |
| &nbsp;&nbsp;kind:BINOMIAL | 2757 | 372 | 307 | 0.881 | 0.900 | 0.890 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 21 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 252 | 41 | 35 | 0.860 | 0.878 | 0.869 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2273 | 347 | 347 | 0.868 | 0.868 | 0.868 |
| &nbsp;&nbsp;lang:en | 4677 | 801 | 770 | 0.854 | 0.859 | 0.856 |
| &nbsp;&nbsp;lang:und | 1965 | 316 | 317 | 0.861 | 0.861 | 0.861 |
| acts | 146 | 142 | 10 | 0.507 | 0.936 | 0.658 |
| contexts | 186 | 221 | 1083 | 0.457 | 0.147 | 0.222 |
| main subject | 208 | 321 | 21 | 0.393 | 0.908 | 0.549 |

## False positives (30 of 1117 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] Hyphodermella core
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Yunnan
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Lindenbergia
- `pensoft:zookeys.1251.145353` [ABBREVIATED] Epiplema himala
- `pensoft:mycokeys.113.140932` [UNINOMIAL] Bambusa
- `pensoft:zookeys.1273.176856` [BINOMIAL] The key
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Clypeus
- `pensoft:zookeys.1217.125780` [ABBREVIATED] Basal maolanensis
- `pensoft:bdj.12.e130385` [UNINOMIAL] Samarina
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Amazonia
- `pensoft:bdj.12.e132915` [UNINOMIAL] Genus
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Mammalian
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis skvortzovii
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Himalaya
- `pensoft:zookeys.1219.134970` [UNINOMIAL] Halmahera
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Aucuba
- `pensoft:zookeys.1232.141693` [UNINOMIAL] Amazonia
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Nexus
- `pensoft:zookeys.1257.165617` [UNINOMIAL] Yunnan
- `pensoft:bdj.12.e72511` [UNINOMIAL] Latreille
- `pensoft:zookeys.1260.167263` [BINOMIAL] In vivo
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Helicon
- `pensoft:phytokeys.252.134081` [UNINOMIAL] Tuber
- `pensoft:zookeys.1276.183701` [UNINOMIAL] Kuala
- `pensoft:zookeys.1283.169111` [BINOMIAL] Amathimysis illifei
- `pensoft:bdj.12.e115464` [UNINOMIAL] Macaronesia
- `pensoft:mycokeys.127.173361` [ABBREVIATED] Leptobacillium leptobactrum var. calidius
- `pensoft:zookeys.1264.140174` [BINOMIAL] Cypris salina
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Nexus
- `pensoft:bdj.12.e141640` [UNINOMIAL] Helicon

## False negatives (30 of 1087 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Fungi
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Xylariomycetidae
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Stylommatophora
- `pensoft:mycokeys.113.140932` [BINOMIAL] Pseudohydropus commenticius
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Harpacticoida
- `pensoft:zookeys.1195.115889` [ABBREVIATED] Leptogenys strena
- `pensoft:zookeys.1217.125780` [ABBREVIATED] Bambusiphaga membranacea
- `pensoft:bdj.12.e130385` [BINOMIAL] Phoenix dactylifera
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Cecidopimpla
- `pensoft:bdj.12.e132915` [UNINOMIAL] APOMYRMINAE
- `pensoft:zookeys.1218.126535` [UNINOMIAL] mice
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis nanoburyatica
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Splendentes
- `pensoft:zookeys.1232.141693` [ABBREVIATED] Nesomyrmex pulcher
- `pensoft:mycokeys.126.174148` [BINOMIAL] Tubeufia africana
- `pensoft:bdj.12.e72511` [ABBREVIATED] Culicoides ignacioi
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Fimbriaphyllia
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Longipediperdon
- `pensoft:phytokeys.252.134081` [UNINOMIAL] Aroideae
- `pensoft:zookeys.1276.183701` [BINOMIAL] Metisolabis punctata
- `pensoft:zookeys.1283.169111` [UNINOMIAL] Crustacea
- `pensoft:bdj.12.e115464` [TRINOMIAL] Frankenia ericifolia subsp. caboverdeana
- `pensoft:mycokeys.127.173361` [ABBREVIATED] Ophiocordyceps peltate
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lilieae
- `pensoft:zookeys.1223.138220` [TRINOMIAL] Sandracottus rotundus ab. reductus
- `pensoft:zookeys.1204.123909` [UNINOMIAL] Paradelius (Sculptomyriola)
- `pensoft:zookeys.1201.123141` [UNINOMIAL] Pectapalcohrus
- `pensoft:zookeys.1229.135950` [BINOMIAL] Barbodes sellifer
- `pensoft:zookeys.1258.145290` [UNINOMIAL] (Myotis)
- `pensoft:zookeys.1230.141900` [ABBREVIATED] Hexomyza simples
