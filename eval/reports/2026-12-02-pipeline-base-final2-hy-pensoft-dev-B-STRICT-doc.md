# pipeline-base-final2-hy on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `4b2f1b2aaa4bf9f3569f1f938b33fff967079643e8fac695348a5bc0b1adc01c`, dictionary `316691`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 1138 recorded false positives, 500 of 1039 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6690 | 1138 | 1039 | 0.855 | 0.866 | 0.860 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1369 | 346 | 389 | 0.798 | 0.779 | 0.788 |
| &nbsp;&nbsp;kind:BINOMIAL | 2760 | 450 | 304 | 0.860 | 0.901 | 0.880 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 14 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 248 | 48 | 39 | 0.838 | 0.864 | 0.851 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2313 | 280 | 307 | 0.892 | 0.883 | 0.887 |
| &nbsp;&nbsp;lang:en | 4721 | 833 | 726 | 0.850 | 0.867 | 0.858 |
| &nbsp;&nbsp;lang:und | 1969 | 305 | 313 | 0.866 | 0.863 | 0.864 |
| acts | 146 | 151 | 10 | 0.492 | 0.936 | 0.645 |
| contexts | 186 | 222 | 1083 | 0.456 | 0.147 | 0.222 |
| main subject | 203 | 302 | 26 | 0.402 | 0.886 | 0.553 |

## False positives (30 of 1138 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] Hyphodermella core
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Hypoxylaceae
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Lindenbergia
- `pensoft:zookeys.1251.145353` [ABBREVIATED] Epiplema himala
- `pensoft:mycokeys.113.140932` [BINOMIAL] Maximum parsimony
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Mesopleura
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Ramya
- `pensoft:bdj.12.e130385` [UNINOMIAL] Samarina
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Amazonia
- `pensoft:bdj.12.e132915` [UNINOMIAL] Overview
- `pensoft:zookeys.1218.126535` [BINOMIAL] Peromyscus occurring
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis skvortzovii
- `pensoft:phytokeys.263.163351` [BINOMIAL] Aspidium splendens
- `pensoft:zookeys.1219.134970` [UNINOMIAL] Scorpaena
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Aucuba
- `pensoft:zookeys.1232.141693` [BINOMIAL] Nesomyrmex ants
- `pensoft:mycokeys.126.174148` [BINOMIAL] Helicotubeufia now
- `pensoft:zookeys.1257.165617` [UNINOMIAL] Wawu
- `pensoft:bdj.12.e72511` [UNINOMIAL] Latreille
- `pensoft:zookeys.1260.167263` [BINOMIAL] Pavona corals
- `pensoft:mycokeys.136.188385` [BINOMIAL] Pseudoperdn subcretaceum
- `pensoft:zookeys.1276.183701` [BINOMIAL] Chaetospania infernalis
- `pensoft:zookeys.1283.169111` [BINOMIAL] Amathimysis illifei
- `pensoft:bdj.12.e115464` [UNINOMIAL] Macaronesia
- `pensoft:mycokeys.127.173361` [BINOMIAL] Ophiocordyceps fungi
- `pensoft:zookeys.1264.140174` [BINOMIAL] Cypris salina
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lophophorum
- `pensoft:zookeys.1223.138220` [BINOMIAL] Epipleura ferrugineus
- `pensoft:zookeys.1291.189894` [UNINOMIAL] Cloresmaria
- `pensoft:zookeys.1204.123909` [ABBREVIATED] Stigmella guangxiensis

## False negatives (30 of 1039 recorded)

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
