# pipeline-evidence-p5 on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `2d645abfa2d3c48f48dc2ca7288dc33eeae7175fb9e65c9da80119708ed14987`, dictionary `316691`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 1315 recorded false positives, 500 of 1017 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6712 | 1315 | 1017 | 0.836 | 0.868 | 0.852 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1362 | 434 | 396 | 0.758 | 0.775 | 0.766 |
| &nbsp;&nbsp;kind:BINOMIAL | 2766 | 392 | 298 | 0.876 | 0.903 | 0.889 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 31 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 255 | 41 | 32 | 0.861 | 0.889 | 0.875 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2329 | 417 | 291 | 0.848 | 0.889 | 0.868 |
| &nbsp;&nbsp;lang:en | 4738 | 933 | 709 | 0.835 | 0.870 | 0.852 |
| &nbsp;&nbsp;lang:und | 1974 | 382 | 308 | 0.838 | 0.865 | 0.851 |
| acts | 146 | 166 | 10 | 0.468 | 0.936 | 0.624 |
| contexts | 186 | 221 | 1083 | 0.457 | 0.147 | 0.222 |
| main subject | 209 | 354 | 20 | 0.371 | 0.913 | 0.528 |

## False positives (30 of 1315 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] Hyphodermella core
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Yunnan
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Lindenbergia
- `pensoft:zookeys.1251.145353` [ABBREVIATED] Epiplema himala
- `pensoft:mycokeys.113.140932` [UNINOMIAL] Bambusa
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Labrum
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Hainan
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Ramya
- `pensoft:bdj.12.e130385` [UNINOMIAL] Illumina
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Amazonia
- `pensoft:bdj.12.e132915` [UNINOMIAL] Genus
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Lempira
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis skvortzovii
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Himalaya
- `pensoft:zookeys.1219.134970` [UNINOMIAL] Halmahera
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Hainan
- `pensoft:zookeys.1232.141693` [UNINOMIAL] Nearctic
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Nexus
- `pensoft:zookeys.1257.165617` [UNINOMIAL] Yunnan
- `pensoft:bdj.12.e72511` [UNINOMIAL] Latreille
- `pensoft:zookeys.1260.167263` [BINOMIAL] In vivo
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Helicon
- `pensoft:phytokeys.252.134081` [UNINOMIAL] Tuber
- `pensoft:zookeys.1276.183701` [UNINOMIAL] Kuala
- `pensoft:zookeys.1283.169111` [ABBREVIATED] H. (Olivaemysis) guitarti
- `pensoft:bdj.12.e115464` [UNINOMIAL] Macaronesia
- `pensoft:mycokeys.127.173361` [BINOMIAL] Ophiocordyceps fungi
- `pensoft:zookeys.1264.140174` [UNINOMIAL] Lysis
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Nexus
- `pensoft:bdj.12.e141640` [UNINOMIAL] Helicon

## False negatives (30 of 1017 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Fungi
- `pensoft:mycokeys.104.117872` [ABBREVIATED] Arecophila coronata
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Stylommatophora
- `pensoft:mycokeys.113.140932` [BINOMIAL] Pseudohydropus commenticius
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Harpacticoida
- `pensoft:zookeys.1195.115889` [ABBREVIATED] Leptogenys strena
- `pensoft:zookeys.1217.125780` [ABBREVIATED] Bambusiphaga membranacea
- `pensoft:bdj.12.e130385` [BINOMIAL] Phoenix dactylifera
- `pensoft:zookeys.1254.168429` [UNINOMIAL] selva
- `pensoft:bdj.12.e132915` [UNINOMIAL] APOMYRMINAE
- `pensoft:zookeys.1218.126535` [UNINOMIAL] mice
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis nanoburyatica
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Splendentes
- `pensoft:zookeys.1232.141693` [ABBREVIATED] Nesomyrmex pulcher
- `pensoft:mycokeys.126.174148` [BINOMIAL] Tubeufia africana
- `pensoft:bdj.12.e72511` [ABBREVIATED] Culicoides ignacioi
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Fimbriaphyllia
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Agaricomycetes
- `pensoft:zookeys.1276.183701` [BINOMIAL] Metisolabis punctata
- `pensoft:zookeys.1283.169111` [UNINOMIAL] Olivaemysis
- `pensoft:bdj.12.e115464` [TRINOMIAL] Frankenia ericifolia subsp. caboverdeana
- `pensoft:mycokeys.127.173361` [ABBREVIATED] Ophiocordyceps peltate
- `pensoft:zookeys.1223.138220` [TRINOMIAL] Sandracottus rotundus ab. reductus
- `pensoft:zookeys.1204.123909` [UNINOMIAL] Paradelius (Sculptomyriola)
- `pensoft:zookeys.1201.123141` [UNINOMIAL] Pectapalcohrus
- `pensoft:zookeys.1229.135950` [BINOMIAL] Barbodes sellifer
- `pensoft:zookeys.1258.145290` [UNINOMIAL] (Myotis)
- `pensoft:zookeys.1230.141900` [ABBREVIATED] Hexomyza simples
- `pensoft:zookeys.1255.162247` [UNINOMIAL] persica
- `pensoft:zookeys.1218.134413` [UNINOMIAL] Insecta
