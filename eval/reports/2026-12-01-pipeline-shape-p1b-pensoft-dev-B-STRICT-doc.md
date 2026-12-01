# pipeline-shape-p1b on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-01

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `4146fa856e28d22e6df8161b437ca961301fbaac2e4015776948d1e37bf2bb05`, dictionary `316691`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 1048 recorded false positives, 500 of 1408 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6321 | 1048 | 1408 | 0.858 | 0.818 | 0.837 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1369 | 346 | 389 | 0.798 | 0.779 | 0.788 |
| &nbsp;&nbsp;kind:BINOMIAL | 2751 | 370 | 313 | 0.881 | 0.898 | 0.890 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 5 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 250 | 41 | 37 | 0.859 | 0.871 | 0.865 |
| &nbsp;&nbsp;kind:UNINOMIAL | 1951 | 286 | 669 | 0.872 | 0.745 | 0.803 |
| &nbsp;&nbsp;lang:en | 4397 | 747 | 1050 | 0.855 | 0.807 | 0.830 |
| &nbsp;&nbsp;lang:und | 1924 | 301 | 358 | 0.865 | 0.843 | 0.854 |
| acts | 145 | 139 | 11 | 0.511 | 0.929 | 0.659 |
| contexts | 186 | 206 | 1083 | 0.474 | 0.147 | 0.224 |
| main subject | 207 | 313 | 22 | 0.398 | 0.904 | 0.553 |

## False positives (30 of 1048 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] Hyphodermella core
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Yunnan
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Westwood
- `pensoft:zookeys.1251.145353` [ABBREVIATED] Epiplema himala
- `pensoft:mycokeys.113.140932` [UNINOMIAL] Bambusa
- `pensoft:zookeys.1273.176856` [BINOMIAL] The key
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Hainan
- `pensoft:zookeys.1217.125780` [ABBREVIATED] Basal maolanensis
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
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Corallites
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Helicon
- `pensoft:zookeys.1276.183701` [BINOMIAL] Chaetospania infernalis
- `pensoft:zookeys.1283.169111` [UNINOMIAL] Guadeloupe
- `pensoft:bdj.12.e115464` [UNINOMIAL] Macaronesia
- `pensoft:mycokeys.127.173361` [UNINOMIAL] Xia
- `pensoft:zookeys.1264.140174` [BINOMIAL] Cypris salina
- `pensoft:zookeys.1223.138220` [BINOMIAL] Sandracottus dejeani
- `pensoft:zookeys.1291.189894` [UNINOMIAL] Cloresmaria
- `pensoft:zookeys.1204.123909` [ABBREVIATED] Scape guangxiensis

## False negatives (30 of 1408 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Fungi
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Xylariomycetidae
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Stylommatophora
- `pensoft:mycokeys.113.140932` [UNINOMIAL] Clavaria
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Harpacticoida
- `pensoft:zookeys.1195.115889` [ABBREVIATED] Leptogenys strena
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Phyllostachys
- `pensoft:bdj.12.e130385` [UNINOMIAL] Diospyros
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Atrophini
- `pensoft:bdj.12.e132915` [UNINOMIAL] APOMYRMINAE
- `pensoft:zookeys.1218.126535` [UNINOMIAL] mice
- `pensoft:phytokeys.247.131353` [UNINOMIAL] Bacillariophyta
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Splendentes
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Spiculogloea
- `pensoft:zookeys.1232.141693` [UNINOMIAL] Forelius
- `pensoft:mycokeys.126.174148` [UNINOMIAL] qixianlingensis
- `pensoft:bdj.12.e72511` [ABBREVIATED] Culicoides ignacioi
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Leptoseris
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Longipediperdon
- `pensoft:phytokeys.252.134081` [UNINOMIAL] Aroideae
- `pensoft:zookeys.1276.183701` [BINOMIAL] Metisolabis punctata
- `pensoft:zookeys.1283.169111` [UNINOMIAL] Strombus
- `pensoft:bdj.12.e115464` [UNINOMIAL] Eucalyptus
- `pensoft:mycokeys.127.173361` [UNINOMIAL] Hypocreales
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lilieae
- `pensoft:zookeys.1223.138220` [TRINOMIAL] Sandracottus rotundus ab. reductus
- `pensoft:zookeys.1204.123909` [UNINOMIAL] Paradelius (Sculptomyriola)
- `pensoft:zookeys.1201.123141` [UNINOMIAL] Myrmecospectra
- `pensoft:zookeys.1229.135950` [UNINOMIAL] Desmopuntius
- `pensoft:zookeys.1258.145290` [UNINOMIAL] (Myotis)
