# pipeline-nognf on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-01

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `ffd95af37019bc7ea86a8a9113d47c9cb4eb8814d77ac6ff064ba0a056e45cba`, dictionary `316691`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 938 recorded false positives, 500 of 1699 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6030 | 938 | 1699 | 0.865 | 0.780 | 0.821 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1382 | 308 | 376 | 0.818 | 0.786 | 0.802 |
| &nbsp;&nbsp;kind:BINOMIAL | 2719 | 397 | 345 | 0.873 | 0.887 | 0.880 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 2 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 227 | 41 | 60 | 0.847 | 0.791 | 0.818 |
| &nbsp;&nbsp;kind:UNINOMIAL | 1702 | 190 | 918 | 0.900 | 0.650 | 0.754 |
| &nbsp;&nbsp;lang:en | 4138 | 700 | 1309 | 0.855 | 0.760 | 0.805 |
| &nbsp;&nbsp;lang:und | 1892 | 238 | 390 | 0.888 | 0.829 | 0.858 |
| acts | 143 | 118 | 13 | 0.548 | 0.917 | 0.686 |
| contexts | 186 | 206 | 1083 | 0.474 | 0.147 | 0.224 |
| main subject | 207 | 292 | 22 | 0.415 | 0.904 | 0.569 |

## False positives (30 of 938 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] Hyphodermella core
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Yunnan
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Orobancheae
- `pensoft:zookeys.1251.145353` [ABBREVIATED] Epiplema himala
- `pensoft:mycokeys.113.140932` [UNINOMIAL] Bambusa
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Hainan
- `pensoft:bdj.12.e130385` [UNINOMIAL] Samarina
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Amazonia
- `pensoft:bdj.12.e132915` [UNINOMIAL] Genus
- `pensoft:zookeys.1218.126535` [BINOMIAL] Peromyscus occurring
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis skvortzovii
- `pensoft:phytokeys.263.163351` [BINOMIAL] Aspidium splendens
- `pensoft:zookeys.1219.134970` [UNINOMIAL] Papua
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Hainan
- `pensoft:zookeys.1232.141693` [BINOMIAL] Leptothorax (Nesomyrmex) pleuriticus
- `pensoft:mycokeys.126.174148` [BINOMIAL] Helicotubeufia now
- `pensoft:zookeys.1257.165617` [UNINOMIAL] Yunnan
- `pensoft:bdj.12.e72511` [UNINOMIAL] Latreille
- `pensoft:zookeys.1260.167263` [BINOMIAL] Pavona coral
- `pensoft:mycokeys.136.188385` [BINOMIAL] Gleba white
- `pensoft:zookeys.1276.183701` [BINOMIAL] Chaetospania infernalis
- `pensoft:zookeys.1283.169111` [UNINOMIAL] Guadeloupe
- `pensoft:bdj.12.e115464` [UNINOMIAL] Macaronesia
- `pensoft:mycokeys.127.173361` [BINOMIAL] Ophiocordyceps fungi
- `pensoft:zookeys.1264.140174` [BINOMIAL] Cypris salina
- `pensoft:zookeys.1223.138220` [BINOMIAL] Elytra ferrugineus
- `pensoft:zookeys.1291.189894` [UNINOMIAL] Cloresmaria
- `pensoft:zookeys.1204.123909` [ABBREVIATED] Stigmella guangxiensis
- `pensoft:zookeys.1201.123141` [BINOMIAL] Laius sarawakensis
- `pensoft:zookeys.1258.145290` [UNINOMIAL] Myotis

## False negatives (30 of 1699 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Roseograndinia
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Cainia
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Rhinanthus
- `pensoft:zookeys.1251.145353` [BINOMIAL] Dysaethria cretacae
- `pensoft:mycokeys.113.140932` [UNINOMIAL] Clavaria
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Harpacticoida
- `pensoft:zookeys.1195.115889` [ABBREVIATED] Leptogenys strena
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Phyllostachys
- `pensoft:bdj.12.e130385` [UNINOMIAL] Diospyros
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Mnioes
- `pensoft:bdj.12.e132915` [UNINOMIAL] APOMYRMINAE
- `pensoft:zookeys.1218.126535` [UNINOMIAL] mice
- `pensoft:phytokeys.247.131353` [UNINOMIAL] Bacillariophyta
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Splendentes
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Spiculogloea
- `pensoft:zookeys.1232.141693` [UNINOMIAL] Forelius
- `pensoft:mycokeys.126.174148` [BINOMIAL] Tubeufia baomeilingensis
- `pensoft:bdj.12.e72511` [UNINOMIAL] Neuroptera
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Porites
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Longipediperdon
- `pensoft:phytokeys.252.134081` [UNINOMIAL] Aroideae
- `pensoft:zookeys.1276.183701` [BINOMIAL] Metisolabis punctata
- `pensoft:zookeys.1283.169111` [UNINOMIAL] Strombus
- `pensoft:bdj.12.e115464` [TRINOMIAL] Devade indistincta
- `pensoft:mycokeys.127.173361` [UNINOMIAL] Hypocreales
- `pensoft:zookeys.1264.140174` [UNINOMIAL] Ilyocypris
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lilieae
- `pensoft:bdj.12.e141640` [UNINOMIAL] Pholcus
- `pensoft:zookeys.1223.138220` [TRINOMIAL] Sandracottus rotundus ab. reductus
- `pensoft:zookeys.1204.123909` [UNINOMIAL] Paradelius (Sculptomyriola)
