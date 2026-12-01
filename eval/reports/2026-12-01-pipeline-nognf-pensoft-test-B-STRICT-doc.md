# pipeline-nognf on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-01

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `ffd95af37019bc7ea86a8a9113d47c9cb4eb8814d77ac6ff064ba0a056e45cba`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 1911 recorded false positives, 500 of 3048 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8159 | 1911 | 3048 | 0.810 | 0.728 | 0.767 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2247 | 430 | 797 | 0.839 | 0.738 | 0.786 |
| &nbsp;&nbsp;kind:BINOMIAL | 3854 | 1078 | 906 | 0.781 | 0.810 | 0.795 |
| &nbsp;&nbsp;kind:TRINOMIAL | 124 | 93 | 108 | 0.571 | 0.534 | 0.552 |
| &nbsp;&nbsp;kind:UNINOMIAL | 1934 | 310 | 1237 | 0.862 | 0.610 | 0.714 |
| &nbsp;&nbsp;lang:en | 7103 | 1617 | 2637 | 0.815 | 0.729 | 0.770 |
| &nbsp;&nbsp;lang:und | 1056 | 294 | 411 | 0.782 | 0.720 | 0.750 |
| acts | 276 | 137 | 29 | 0.668 | 0.905 | 0.769 |
| contexts | 266 | 440 | 1275 | 0.377 | 0.173 | 0.237 |
| main subject | 403 | 486 | 42 | 0.453 | 0.906 | 0.604 |

## False positives (30 of 1911 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Talavera
- `pensoft:bdj.14.e161845` [UNINOMIAL] Molina
- `pensoft:bdj.12.e118010` [UNINOMIAL] Pina
- `pensoft:bdj.14.e191590` [UNINOMIAL] Linnaeus
- `pensoft:zookeys.1196.117947` [BINOMIAL] Paratype series
- `pensoft:mycokeys.110.134132` [BINOMIAL] Coleopteran larvae
- `pensoft:bdj.14.e186195` [UNINOMIAL] Antonina
- `pensoft:bdj.12.e134521` [BINOMIAL] Ischnochiton (Ischnochiton) boninensis
- `pensoft:mycokeys.124.172775` [BINOMIAL] Hainan sandy
- `pensoft:bdj.14.e180342` [UNINOMIAL] Lazarina
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Zetterstedt
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Hainan
- `pensoft:zookeys.1268.173464` [BINOMIAL] Cristaria recorded
- `pensoft:mycokeys.123.160960` [BINOMIAL] Daldinia fungi
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Semiorbis
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Hainan
- `pensoft:zookeys.1275.178507` [BINOMIAL] Cyrtodactylus samples
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Yunnan
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [BINOMIAL] Silene taxa
- `pensoft:zookeys.1258.168452` [BINOMIAL] Monomicrocaryon now
- `pensoft:mycokeys.128.178090` [UNINOMIAL] Yunnan
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens one
- `pensoft:bdj.12.e116039` [UNINOMIAL] Murina
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Tanzania
- `pensoft:zookeys.1216.128080` [BINOMIAL] Dorsum convex
- `pensoft:zookeys.1240.151021` [ABBREVIATED] Parastenocaris halophila
- `pensoft:phytokeys.263.163711` [ABBREVIATED] Pternopetalum botrychioides

## False negatives (30 of 3048 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Heliocosmidae
- `pensoft:bdj.14.e161845` [UNINOMIAL] Chaetopleura
- `pensoft:bdj.12.e118010` [BINOMIAL] Ephippigerida rosae
- `pensoft:bdj.14.e191590` [UNINOMIAL] Amorpha
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ornata
- `pensoft:mycokeys.110.134132` [UNINOMIAL] Hypocreales
- `pensoft:bdj.14.e186195` [UNINOMIAL] crustacea
- `pensoft:zookeys.1279.188050` [BINOMIAL] Achalinus quangi
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Andropogoneae
- `pensoft:bdj.12.e134521` [UNINOMIAL] Chiton
- `pensoft:mycokeys.124.172775` [UNINOMIAL] Cavernicolarum
- `pensoft:bdj.14.e180342` [UNINOMIAL] Hieracium
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Cyclorrhapha
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Mortierellomycota
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Metrodolrinae
- `pensoft:zookeys.1225.125030` [UNINOMIAL] (Armadillidium)
- `pensoft:zookeys.1268.173464` [UNINOMIAL] Cristariina
- `pensoft:zookeys.1214.132950` [UNINOMIAL] Harpaticoida
- `pensoft:mycokeys.123.160960` [UNINOMIAL] Hypoxylon
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Petrocodon
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Hypocreales
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Pestalotia
- `pensoft:zookeys.1275.178507` [UNINOMIAL] Calodactylodes
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Agapetes
- `pensoft:zookeys.1265.168108` [UNINOMIAL] elpidius
- `pensoft:phytokeys.257.153202` [UNINOMIAL] Silene
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Acari
- `pensoft:zookeys.1258.168452` [UNINOMIAL] Ciliophora
- `pensoft:mycokeys.128.178090` [UNINOMIAL] Cainia
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens nushanensis
