# pipeline-ceiling on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-01

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `053e82fb16fc31f0dc614ed819c2325e6aaa80ab3fe05657f601b8126dbb06bd`, dictionary `316691`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 5000 recorded false positives, 500 of 968 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6761 | 6280 | 968 | 0.518 | 0.875 | 0.651 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1376 | 322 | 382 | 0.810 | 0.783 | 0.796 |
| &nbsp;&nbsp;kind:BINOMIAL | 2760 | 896 | 304 | 0.755 | 0.901 | 0.821 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 57 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 226 | 61 | 61 | 0.787 | 0.787 | 0.787 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2399 | 4944 | 221 | 0.327 | 0.916 | 0.482 |
| &nbsp;&nbsp;lang:en | 4778 | 4789 | 669 | 0.499 | 0.877 | 0.636 |
| &nbsp;&nbsp;lang:und | 1983 | 1491 | 299 | 0.571 | 0.869 | 0.689 |
| acts | 140 | 186 | 16 | 0.429 | 0.897 | 0.581 |
| contexts | 186 | 324 | 1083 | 0.365 | 0.147 | 0.209 |
| main subject | 203 | 414 | 26 | 0.329 | 0.886 | 0.480 |

## False positives (30 of 5000 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Accepted
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Yunnan
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Accepted
- `pensoft:zookeys.1251.145353` [UNINOMIAL] China
- `pensoft:mycokeys.113.140932` [UNINOMIAL] China
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Accepted
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Hainan
- `pensoft:zookeys.1217.125780` [UNINOMIAL] China
- `pensoft:bdj.12.e130385` [UNINOMIAL] Jun
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Amazonia
- `pensoft:bdj.12.e132915` [UNINOMIAL] Overview
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Taxonomic
- `pensoft:phytokeys.247.131353` [UNINOMIAL] Accepted
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Accepted
- `pensoft:zookeys.1219.134970` [UNINOMIAL] Accepted
- `pensoft:mycokeys.123.161540` [UNINOMIAL] China
- `pensoft:zookeys.1232.141693` [UNINOMIAL] The
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Hainan
- `pensoft:zookeys.1257.165617` [UNINOMIAL] Yunnan
- `pensoft:bdj.12.e72511` [UNINOMIAL] Latreille
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Accepted
- `pensoft:mycokeys.136.188385` [UNINOMIAL] China
- `pensoft:phytokeys.252.134081` [UNINOMIAL] Nepal
- `pensoft:zookeys.1276.183701` [UNINOMIAL] Accepted
- `pensoft:zookeys.1283.169111` [UNINOMIAL] Accepted
- `pensoft:bdj.12.e115464` [UNINOMIAL] Macaronesia
- `pensoft:mycokeys.127.173361` [UNINOMIAL] China
- `pensoft:zookeys.1264.140174` [UNINOMIAL] Accepted
- `pensoft:phytokeys.252.135155` [UNINOMIAL] China
- `pensoft:bdj.12.e141640` [UNINOMIAL] Hebei

## False negatives (30 of 968 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Fungi
- `pensoft:mycokeys.104.117872` [ABBREVIATED] Arecophila coronata
- `pensoft:phytokeys.275.192014` [ABBREVIATED] Bombus hortorum
- `pensoft:zookeys.1251.145353` [BINOMIAL] Dysaethria cretacae
- `pensoft:mycokeys.113.140932` [BINOMIAL] Pseudohydropus commenticius
- `pensoft:zookeys.1273.176856` [ABBREVIATED] Scottolana longipes sensu
- `pensoft:zookeys.1195.115889` [ABBREVIATED] Leptogenys strena
- `pensoft:zookeys.1217.125780` [BINOMIAL] Malaxa bakeri
- `pensoft:zookeys.1254.168429` [UNINOMIAL] selva
- `pensoft:bdj.12.e132915` [UNINOMIAL] APOMYRMINAE
- `pensoft:zookeys.1218.126535` [UNINOMIAL] mice
- `pensoft:phytokeys.247.131353` [TRINOMIAL] Cocconeis placentula Ehrenberg var. baicalensis
- `pensoft:phytokeys.263.163351` [TRINOMIAL] Dryopteris subg. (Dryopteris)
- `pensoft:zookeys.1232.141693` [ABBREVIATED] Nesomyrmex pulcher
- `pensoft:mycokeys.126.174148` [UNINOMIAL] qixianlingensis
- `pensoft:bdj.12.e72511` [BINOMIAL] Culicoides (Oecacta) alahialinus
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Fimbriaphyllia
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Agaricomycetes
- `pensoft:zookeys.1276.183701` [BINOMIAL] Metisolabis punctata
- `pensoft:zookeys.1283.169111` [BINOMIAL] Mysidium (Mysidium) cubanense
- `pensoft:bdj.12.e115464` [TRINOMIAL] Devade indistincta
- `pensoft:mycokeys.127.173361` [ABBREVIATED] Ophiocordyceps peltate
- `pensoft:zookeys.1264.140174` [BINOMIAL] Cyprinotus dubrea
- `pensoft:zookeys.1223.138220` [TRINOMIAL] Sandracottus rotundus ab. reductus
- `pensoft:zookeys.1204.123909` [UNINOMIAL] Paradelius (Sculptomyriola)
- `pensoft:zookeys.1201.123141` [UNINOMIAL] Pectapalcohrus
- `pensoft:zookeys.1229.135950` [BINOMIAL] Barbodes sellifer
- `pensoft:zookeys.1258.145290` [UNINOMIAL] (Myotis)
- `pensoft:zookeys.1230.141900` [ABBREVIATED] Ophiomyia pinguis
- `pensoft:zookeys.1255.162247` [ABBREVIATED] Sillago sihma
