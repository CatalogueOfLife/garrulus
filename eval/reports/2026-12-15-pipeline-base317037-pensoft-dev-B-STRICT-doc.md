# pipeline-base317037 on pensoft / dev (mode B, match STRICT, document level)

Date: 2026-12-15

Documents: 97

Finder: pipeline 0.1.0-SNAPSHOT, config `cea3e8b1347c3ef89da7e6bc84577993291a5f7afaf3315f80c8d7f7bfb77bf9`, dictionary `317037`

- Mode B: 97 of 100 documents converted from PDF by GROBID and scored; 3 skipped (download or conversion failed): pensoft:mycokeys.141.209886, pensoft:zookeys.1293.199475, pensoft:zookeys.1293.201884.
- PDF sources: 94 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 3 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 1062 recorded false positives, 500 of 1057 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 6666 | 1062 | 1057 | 0.863 | 0.863 | 0.863 |
| &nbsp;&nbsp;kind:ABBREVIATED | 1382 | 327 | 376 | 0.809 | 0.786 | 0.797 |
| &nbsp;&nbsp;kind:BINOMIAL | 2755 | 435 | 309 | 0.864 | 0.899 | 0.881 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 7 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 245 | 54 | 36 | 0.819 | 0.872 | 0.845 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2284 | 239 | 336 | 0.905 | 0.872 | 0.888 |
| &nbsp;&nbsp;lang:en | 4702 | 771 | 740 | 0.859 | 0.864 | 0.862 |
| &nbsp;&nbsp;lang:und | 1964 | 291 | 317 | 0.871 | 0.861 | 0.866 |
| acts | 146 | 150 | 10 | 0.493 | 0.936 | 0.646 |
| contexts | 186 | 218 | 1083 | 0.460 | 0.147 | 0.222 |
| main subject | 202 | 299 | 27 | 0.403 | 0.882 | 0.553 |

## False positives (30 of 1062 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] Hyphodermella core
- `pensoft:mycokeys.104.117872` [UNINOMIAL] Hypoxylaceae
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Lindenbergia
- `pensoft:zookeys.1251.145353` [ABBREVIATED] Epiplema himala
- `pensoft:mycokeys.113.140932` [BINOMIAL] Maximum parsimony
- `pensoft:zookeys.1195.115889` [UNINOMIAL] Mesopleura
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Ramya
- `pensoft:bdj.12.e130385` [UNINOMIAL] Samarina
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Amazonia
- `pensoft:bdj.12.e132915` [UNINOMIAL] Ambakina
- `pensoft:zookeys.1218.126535` [BINOMIAL] Peromyscus occurring
- `pensoft:phytokeys.247.131353` [ABBREVIATED] Cocconeis skvortzovii
- `pensoft:phytokeys.263.163351` [BINOMIAL] Aspidium splendens
- `pensoft:zookeys.1219.134970` [UNINOMIAL] Scorpaena
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Aucuba
- `pensoft:zookeys.1232.141693` [BINOMIAL] Nesomyrmex ants
- `pensoft:mycokeys.126.174148` [BINOMIAL] Helicotubeufia now
- `pensoft:zookeys.1257.165617` [BINOMIAL] Canthus rostralis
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

## False negatives (30 of 1057 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] Philodendron
- `pensoft:phytokeys.275.192014` [UNINOMIAL] Plecoptera
- `pensoft:zookeys.1251.145353` [BINOMIAL] Dysaethria cretacae
- `pensoft:mycokeys.113.140932` [BINOMIAL] Pseudohydropus commenticius
- `pensoft:zookeys.1273.176856` [UNINOMIAL] Harpacticoida
- `pensoft:zookeys.1195.115889` [ABBREVIATED] Leptogenys strena
- `pensoft:zookeys.1217.125780` [UNINOMIAL] Poales
- `pensoft:zookeys.1254.168429` [UNINOMIAL] Mnioes
- `pensoft:bdj.12.e132915` [UNINOMIAL] APOMYRMINAE
- `pensoft:zookeys.1218.126535` [UNINOMIAL] mice
- `pensoft:phytokeys.247.131353` [UNINOMIAL] baicalensis
- `pensoft:phytokeys.263.163351` [UNINOMIAL] Splendentes
- `pensoft:zookeys.1232.141693` [UNINOMIAL] Pheidole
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
- `pensoft:zookeys.1218.134413` [UNINOMIAL] Insecta
