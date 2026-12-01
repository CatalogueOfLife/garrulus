# pipeline-base-p2 on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `b23d6b07c7c9b6f3977c6edefa84cb16dc2a2b824e48c319cd51ba65c2604f1a`, dictionary `316691`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 1122 recorded false positives, 500 of 1041 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6688 | 1122 | 1041 | 0.856 | 0.865 | 0.861 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1371 | 319 | 387 | 0.811 | 0.780 | 0.795 |
| &nbsp;&nbsp;kind:BINOMIAL | 2760 | 473 | 304 | 0.854 | 0.901 | 0.877 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 12 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 247 | 47 | 40 | 0.840 | 0.861 | 0.850 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2310 | 271 | 310 | 0.895 | 0.882 | 0.888 |
| &nbsp;&nbsp;lang:en | 4716 | 822 | 731 | 0.852 | 0.866 | 0.859 |
| &nbsp;&nbsp;lang:und | 1972 | 300 | 310 | 0.868 | 0.864 | 0.866 |
| acts | 146 | 150 | 10 | 0.493 | 0.936 | 0.646 |
| contexts | 186 | 222 | 1083 | 0.456 | 0.147 | 0.222 |
| main subject | 203 | 300 | 26 | 0.404 | 0.886 | 0.555 |

## False positives (30 of 1122 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] Hyphodermella core
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Hypoxylaceae
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Lindenbergia
- `pensoft:zookeys.1251.145353` [ABBREVIATED] Epiplema himala
- `pensoft:mycokeys.113.140932` [BINOMIAL] Maximum parsimony
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Mesopleura
- `pensoft:zookeys.1217.125780` [BINOMIAL] Tegula dark
- `pensoft:bdj.12.e130385` [UNINOMIAL] Samarina
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Amazonia
- `pensoft:bdj.12.e132915` [TRINOMIAL] Dorylus kohli indocilis
- `pensoft:zookeys.1218.126535` [BINOMIAL] Peromyscus occurring
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis skvortzovii
- `pensoft:phytokeys.263.163351` [INFRAGENERIC] Nothoperanema (Tagawa)
- `pensoft:zookeys.1219.134970` [UNINOMIAL] Scorpaena
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Aucuba
- `pensoft:zookeys.1232.141693` [UNINOMIAL] Arauca
- `pensoft:mycokeys.126.174148` [BINOMIAL] Helicotubeufia now
- `pensoft:zookeys.1257.165617` [UNINOMIAL] Wawu
- `pensoft:bdj.12.e72511` [UNINOMIAL] Latreille
- `pensoft:zookeys.1260.167263` [BINOMIAL] Pavona corals
- `pensoft:mycokeys.136.188385` [BINOMIAL] Pseudoperdn subcretaceum
- `pensoft:zookeys.1276.183701` [BINOMIAL] Chaetospania infernalis
- `pensoft:zookeys.1283.169111` [UNINOMIAL] Antipa
- `pensoft:bdj.12.e115464` [UNINOMIAL] Macaronesia
- `pensoft:mycokeys.127.173361` [BINOMIAL] Ophiocordyceps fungi
- `pensoft:zookeys.1264.140174` [BINOMIAL] Cypris salina
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lophophorum
- `pensoft:zookeys.1223.138220` [BINOMIAL] Elytra ferrugineus
- `pensoft:zookeys.1291.189894` [UNINOMIAL] Cloresmaria
- `pensoft:zookeys.1204.123909` [ABBREVIATED] Stigmella guangxiensis

## False negatives (30 of 1041 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Philodendron
- `pensoft:mycokeys.104.117872` [ABBREVIATED] Arecophila coronata
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Plecoptera
- `pensoft:zookeys.1251.145353` [BINOMIAL] Dysaethria cretacae
- `pensoft:mycokeys.113.140932` [BINOMIAL] Pseudohydropus commenticius
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Harpacticoida
- `pensoft:zookeys.1195.115889` [ABBREVIATED] Leptogenys strena
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Poales
- `pensoft:zookeys.1254.168429` [UNINOMIAL] selva
- `pensoft:bdj.12.e132915` [UNINOMIAL] APOMYRMINAE
- `pensoft:zookeys.1218.126535` [UNINOMIAL] mice
- `pensoft:phytokeys.247.131353` [TRINOMIAL] Cocconeis placentula Ehrenberg var. baicalensis
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Splendentes
- `pensoft:zookeys.1232.141693` [ABBREVIATED] Nesomyrmex pulcher
- `pensoft:mycokeys.126.174148` [UNINOMIAL] qixianlingensis
- `pensoft:bdj.12.e72511` [BINOMIAL] Culicoides (Oecacta) alahialinus
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Fimbriaphyllia
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Fungi
- `pensoft:zookeys.1276.183701` [BINOMIAL] Metisolabis punctata
- `pensoft:zookeys.1283.169111` [BINOMIAL] Mysidium (Mysidium) cubanense
- `pensoft:bdj.12.e115464` [UNINOMIAL] Eucalyptus
- `pensoft:mycokeys.127.173361` [ABBREVIATED] Ophiocordyceps peltate
- `pensoft:zookeys.1264.140174` [BINOMIAL] Cyprinotus dubrea
- `pensoft:zookeys.1223.138220` [TRINOMIAL] Sandracottus rotundus ab. reductus
- `pensoft:zookeys.1204.123909` [UNINOMIAL] Paradelius (Sculptomyriola)
- `pensoft:zookeys.1201.123141` [UNINOMIAL] Pectapalcohrus
- `pensoft:zookeys.1229.135950` [BINOMIAL] Barbodes sellifer
- `pensoft:zookeys.1258.145290` [UNINOMIAL] (Myotis)
- `pensoft:zookeys.1230.141900` [ABBREVIATED] Ophiomyia pinguis
- `pensoft:zookeys.1255.162247` [ABBREVIATED] Sillago sihma
