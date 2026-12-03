# pipeline-evidence-p12-hy2 on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-03

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `009881e9fa56bbc0207cc6fbc8330deba17ed90542b2761440d64d5a6deeb849`, dictionary `316691`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 1158 recorded false positives, 500 of 1125 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6598 | 1158 | 1125 | 0.851 | 0.854 | 0.853 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1360 | 429 | 398 | 0.760 | 0.774 | 0.767 |
| &nbsp;&nbsp;kind:BINOMIAL | 2742 | 351 | 322 | 0.887 | 0.895 | 0.891 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 24 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 253 | 38 | 28 | 0.869 | 0.900 | 0.885 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2243 | 316 | 377 | 0.877 | 0.856 | 0.866 |
| &nbsp;&nbsp;lang:en | 4639 | 810 | 803 | 0.851 | 0.852 | 0.852 |
| &nbsp;&nbsp;lang:und | 1959 | 348 | 322 | 0.849 | 0.859 | 0.854 |
| acts | 146 | 164 | 10 | 0.471 | 0.936 | 0.627 |
| contexts | 186 | 219 | 1083 | 0.459 | 0.147 | 0.222 |
| main subject | 208 | 342 | 21 | 0.378 | 0.908 | 0.534 |

## False positives (30 of 1158 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] Hyphodermella core
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Hypoxylaceae
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Lindenbergia
- `pensoft:zookeys.1251.145353` [ABBREVIATED] Epiplema himala
- `pensoft:mycokeys.113.140932` [UNINOMIAL] Bambusa
- `pensoft:zookeys.1273.176856` [BINOMIAL] The key
- `pensoft:zookeys.1195.115889` [BINOMIAL] In full-face
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Ramya
- `pensoft:bdj.12.e130385` [UNINOMIAL] Samarina
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Amazonia
- `pensoft:bdj.12.e132915` [UNINOMIAL] Ambakina
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Lempira
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis skvortzovii
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Himalaya
- `pensoft:zookeys.1219.134970` [UNINOMIAL] Halmahera
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Aucuba
- `pensoft:zookeys.1232.141693` [UNINOMIAL] Nearctic
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Tanzania
- `pensoft:zookeys.1257.165617` [UNINOMIAL] Wawu
- `pensoft:bdj.12.e72511` [UNINOMIAL] Latreille
- `pensoft:zookeys.1260.167263` [BINOMIAL] In vivo
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Helicon
- `pensoft:phytokeys.252.134081` [UNINOMIAL] Tuber
- `pensoft:zookeys.1276.183701` [UNINOMIAL] Kuala
- `pensoft:zookeys.1283.169111` [ABBREVIATED] H. (Olivaemysis) guitarti
- `pensoft:bdj.12.e115464` [UNINOMIAL] Macaronesia
- `pensoft:mycokeys.127.173361` [ABBREVIATED] Leptobacillium leptobactrum var. calidius
- `pensoft:zookeys.1264.140174` [BINOMIAL] Cypris salina
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Talavera
- `pensoft:bdj.12.e141640` [UNINOMIAL] Helicon

## False negatives (30 of 1125 recorded)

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
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis nanoburyatica
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Splendentes
- `pensoft:zookeys.1232.141693` [ABBREVIATED] Nesomyrmex pulcher
- `pensoft:mycokeys.126.174148` [BINOMIAL] Tubeufia africana
- `pensoft:bdj.12.e72511` [ABBREVIATED] Culicoides ignacioi
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Leptoseris
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Fungi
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
