# pipeline-evidence-p11 on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `efd874493a26af035f8149b50a664fa301c4419d074a585f454623ab5b6288cd`, dictionary `316691`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 1062 recorded false positives, 500 of 1179 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6550 | 1062 | 1179 | 0.860 | 0.847 | 0.854 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1360 | 429 | 398 | 0.760 | 0.774 | 0.767 |
| &nbsp;&nbsp;kind:BINOMIAL | 2744 | 354 | 320 | 0.886 | 0.896 | 0.891 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 19 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 252 | 39 | 35 | 0.866 | 0.878 | 0.872 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2194 | 221 | 426 | 0.908 | 0.837 | 0.871 |
| &nbsp;&nbsp;lang:en | 4606 | 757 | 841 | 0.859 | 0.846 | 0.852 |
| &nbsp;&nbsp;lang:und | 1944 | 305 | 338 | 0.864 | 0.852 | 0.858 |
| acts | 145 | 161 | 11 | 0.474 | 0.929 | 0.628 |
| contexts | 186 | 216 | 1083 | 0.463 | 0.147 | 0.223 |
| main subject | 205 | 335 | 24 | 0.380 | 0.895 | 0.533 |

## False positives (30 of 1062 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] Hyphodermella core
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Hypoxylaceae
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Lindenbergia
- `pensoft:zookeys.1251.145353` [ABBREVIATED] Epiplema himala
- `pensoft:mycokeys.113.140932` [UNINOMIAL] Bambusa
- `pensoft:zookeys.1273.176856` [BINOMIAL] The key
- `pensoft:zookeys.1195.115889` [BINOMIAL] In full-face
- `pensoft:zookeys.1217.125780` [ABBREVIATED] Basal maolanensis
- `pensoft:bdj.12.e130385` [UNINOMIAL] Samarina
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Amazonia
- `pensoft:bdj.12.e132915` [TRINOMIAL] Dorylus kohli indocilis
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Lempira
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis skvortzovii
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Himalaya
- `pensoft:zookeys.1219.134970` [UNINOMIAL] Scorpaena
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Aucuba
- `pensoft:zookeys.1232.141693` [BINOMIAL] Leptothorax (Nesomyrmex) pleuriticus
- `pensoft:mycokeys.126.174148` [BINOMIAL] Helicotubeufia now
- `pensoft:zookeys.1257.165617` [ABBREVIATED] Amolops liangshanensis
- `pensoft:bdj.12.e72511` [UNINOMIAL] Negarnaviricota
- `pensoft:zookeys.1260.167263` [BINOMIAL] In vivo
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Helicon
- `pensoft:zookeys.1276.183701` [UNINOMIAL] Kuala
- `pensoft:zookeys.1283.169111` [ABBREVIATED] H. (Olivaemysis) guitarti
- `pensoft:bdj.12.e115464` [UNINOMIAL] Macaronesia
- `pensoft:mycokeys.127.173361` [ABBREVIATED] Leptobacillium leptobactrum var. calidius
- `pensoft:zookeys.1264.140174` [BINOMIAL] Cypris salina
- `pensoft:bdj.12.e141640` [UNINOMIAL] Helicon
- `pensoft:zookeys.1223.138220` [UNINOMIAL] Sumba
- `pensoft:zookeys.1291.189894` [UNINOMIAL] Cloresmaria

## False negatives (30 of 1179 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Fungi
- `pensoft:mycokeys.104.117872` [ABBREVIATED] Arecophila coronata
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Stylommatophora
- `pensoft:mycokeys.113.140932` [BINOMIAL] Pseudohydropus commenticius
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Harpacticoida
- `pensoft:zookeys.1195.115889` [ABBREVIATED] Leptogenys strena
- `pensoft:zookeys.1217.125780` [ABBREVIATED] Bambusiphaga membranacea
- `pensoft:bdj.12.e130385` [BINOMIAL] Phoenix dactylifera
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Mnioes
- `pensoft:bdj.12.e132915` [UNINOMIAL] APOMYRMINAE
- `pensoft:zookeys.1218.126535` [UNINOMIAL] mice
- `pensoft:phytokeys.247.131353` [UNINOMIAL] Bacillariophyta
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Splendentes
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Mycogloea
- `pensoft:zookeys.1232.141693` [UNINOMIAL] Forelius
- `pensoft:mycokeys.126.174148` [BINOMIAL] Tubeufia africana
- `pensoft:bdj.12.e72511` [ABBREVIATED] Culicoides ignacioi
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Leptoseris
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Fungi
- `pensoft:zookeys.1276.183701` [BINOMIAL] Metisolabis punctata
- `pensoft:zookeys.1283.169111` [UNINOMIAL] Crustacea
- `pensoft:bdj.12.e115464` [UNINOMIAL] Eucalyptus
- `pensoft:mycokeys.127.173361` [ABBREVIATED] Ophiocordyceps peltate
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Fritillaria
- `pensoft:zookeys.1223.138220` [TRINOMIAL] Sandracottus rotundus ab. reductus
- `pensoft:zookeys.1204.123909` [UNINOMIAL] Paradelius (Sculptomyriola)
- `pensoft:zookeys.1201.123141` [UNINOMIAL] Pectapalcohrus
- `pensoft:zookeys.1229.135950` [UNINOMIAL] Oliotius
- `pensoft:zookeys.1258.145290` [UNINOMIAL] (Myotis)
- `pensoft:bdj.14.e189256` [UNINOMIAL] Heteroptera
