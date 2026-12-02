# pipeline-evidence-p13 on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `aa89f38b7b9a9177fbc2f2caccd93936b7f0993896657858edcad16af33dc4d5`, dictionary `316691`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 1066 recorded false positives, 500 of 1571 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6158 | 1066 | 1571 | 0.852 | 0.797 | 0.824 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1360 | 429 | 398 | 0.760 | 0.774 | 0.767 |
| &nbsp;&nbsp;kind:BINOMIAL | 2750 | 379 | 314 | 0.879 | 0.898 | 0.888 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 20 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 254 | 40 | 33 | 0.864 | 0.885 | 0.874 |
| &nbsp;&nbsp;kind:UNINOMIAL | 1794 | 198 | 826 | 0.901 | 0.685 | 0.778 |
| &nbsp;&nbsp;lang:en | 4291 | 761 | 1156 | 0.849 | 0.788 | 0.817 |
| &nbsp;&nbsp;lang:und | 1867 | 305 | 415 | 0.860 | 0.818 | 0.838 |
| acts | 145 | 160 | 11 | 0.475 | 0.929 | 0.629 |
| contexts | 186 | 202 | 1083 | 0.479 | 0.147 | 0.225 |
| main subject | 202 | 295 | 27 | 0.406 | 0.882 | 0.556 |

## False positives (30 of 1066 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] Hyphodermella core
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Hypoxylaceae
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Lindenbergia
- `pensoft:zookeys.1251.145353` [ABBREVIATED] Epiplema himala
- `pensoft:mycokeys.113.140932` [UNINOMIAL] Bambusa
- `pensoft:zookeys.1273.176856` [BINOMIAL] The key
- `pensoft:zookeys.1195.115889` [BINOMIAL] In full-face
- `pensoft:zookeys.1217.125780` [ABBREVIATED] Basal maolanensis
- `pensoft:bdj.12.e130385` [UNINOMIAL] Dipterocarpaceae
- `pensoft:zookeys.1254.168429` [BINOMIAL] Neotropical banchine
- `pensoft:bdj.12.e132915` [INFRAGENERIC] Wamba (Kwilu)
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Honduran
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis skvortzovii
- `pensoft:phytokeys.263.163351` [INFRAGENERIC] Dryopteris subg. Dryopteris
- `pensoft:zookeys.1219.134970` [UNINOMIAL] Capricorn
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Aucuba
- `pensoft:zookeys.1232.141693` [BINOMIAL] Leptothorax (Nesomyrmex) pleuriticus
- `pensoft:mycokeys.126.174148` [BINOMIAL] Helicotubeufia now
- `pensoft:zookeys.1257.165617` [ABBREVIATED] Amolops liangshanensis
- `pensoft:bdj.12.e72511` [UNINOMIAL] Negarnaviricota
- `pensoft:zookeys.1260.167263` [BINOMIAL] In vivo
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Leptocaulis
- `pensoft:phytokeys.252.134081` [UNINOMIAL] Areae
- `pensoft:zookeys.1276.183701` [BINOMIAL] Chaetospania infernalis
- `pensoft:zookeys.1283.169111` [ABBREVIATED] H. (Olivaemysis) guitarti
- `pensoft:bdj.12.e115464` [BINOMIAL] Frankenia ericifolia
- `pensoft:mycokeys.127.173361` [BINOMIAL] Ophiocordyceps fungi
- `pensoft:zookeys.1264.140174` [BINOMIAL] Cypris salina
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lophophorum
- `pensoft:zookeys.1223.138220` [BINOMIAL] Epipleura ferrugineus

## False negatives (30 of 1571 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Philodendron
- `pensoft:mycokeys.104.117872` [ABBREVIATED] Arecophila coronata
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Hemiptera
- `pensoft:zookeys.1251.145353` [BINOMIAL] Dysaethria cretacae
- `pensoft:mycokeys.113.140932` [UNINOMIAL] Xenosperma
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Harpacticoida
- `pensoft:zookeys.1195.115889` [ABBREVIATED] Leptogenys strena
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Hemiptera
- `pensoft:bdj.12.e130385` [BINOMIAL] Phoenix dactylifera
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Mnioes
- `pensoft:bdj.12.e132915` [UNINOMIAL] APOMYRMINAE
- `pensoft:zookeys.1218.126535` [UNINOMIAL] mice
- `pensoft:phytokeys.247.131353` [UNINOMIAL] Bacillariophyta
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Splendentes
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Mycogloea
- `pensoft:zookeys.1232.141693` [UNINOMIAL] Forelius
- `pensoft:mycokeys.126.174148` [UNINOMIAL] qixianlingensis
- `pensoft:zookeys.1257.165617` [UNINOMIAL] Anura
- `pensoft:bdj.12.e72511` [UNINOMIAL] Neuroptera
- `pensoft:zookeys.1260.167263` [UNINOMIAL] Leptoseris
- `pensoft:mycokeys.136.188385` [UNINOMIAL] Fungi
- `pensoft:phytokeys.252.134081` [UNINOMIAL] Aroideae
- `pensoft:zookeys.1276.183701` [BINOMIAL] Metisolabis punctata
- `pensoft:zookeys.1283.169111` [UNINOMIAL] Crustacea
- `pensoft:bdj.12.e115464` [UNINOMIAL] Eucalyptus
- `pensoft:mycokeys.127.173361` [UNINOMIAL] Hypocreales
- `pensoft:zookeys.1264.140174` [UNINOMIAL] Ilyocypris
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lilieae
- `pensoft:zookeys.1223.138220` [TRINOMIAL] Sandracottus rotundus ab. reductus
- `pensoft:zookeys.1291.189894` [UNINOMIAL] Hemiptera
