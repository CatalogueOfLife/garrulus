# pipeline-evidence-p12-hy2 on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-03

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `009881e9fa56bbc0207cc6fbc8330deba17ed90542b2761440d64d5a6deeb849`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2240 recorded false positives, 500 of 2330 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8850 | 2240 | 2330 | 0.798 | 0.792 | 0.795 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2242 | 569 | 791 | 0.798 | 0.739 | 0.767 |
| &nbsp;&nbsp;kind:BINOMIAL | 3910 | 1048 | 850 | 0.789 | 0.821 | 0.805 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 29 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 161 | 90 | 55 | 0.641 | 0.745 | 0.690 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2537 | 504 | 634 | 0.834 | 0.800 | 0.817 |
| &nbsp;&nbsp;lang:en | 7751 | 1923 | 1962 | 0.801 | 0.798 | 0.800 |
| &nbsp;&nbsp;lang:und | 1099 | 317 | 368 | 0.776 | 0.749 | 0.762 |
| acts | 285 | 177 | 20 | 0.617 | 0.934 | 0.743 |
| contexts | 266 | 474 | 1275 | 0.359 | 0.173 | 0.233 |
| main subject | 417 | 518 | 28 | 0.446 | 0.937 | 0.604 |

## False positives (30 of 2240 recorded)

- `pensoft:zookeys.1291.204651` [BINOMIAL] Bayesian inference
- `pensoft:bdj.12.e118010` [UNINOMIAL] Cordillera
- `pensoft:bdj.14.e191590` [UNINOMIAL] Canis
- `pensoft:mycokeys.110.134132` [BINOMIAL] Wang tris
- `pensoft:bdj.14.e186195` [UNINOMIAL] Antonina
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Lapa
- `pensoft:bdj.12.e134521` [BINOMIAL] Ischnochiton (Ischnochiton) boninensis
- `pensoft:mycokeys.124.172775` [INFRAGENERIC] Aspergillus subgenus Nidulantes
- `pensoft:bdj.14.e180342` [UNINOMIAL] Ceratophyllaceae
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Ozimek
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Mya
- `pensoft:zookeys.1225.125030` [UNINOMIAL] Armadillidium
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anemina arcaeformi
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Hy. fuscum
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Semiorbis
- `pensoft:mycokeys.107.122026` [ABBREVIATED] Phoenix spathulata
- `pensoft:zookeys.1275.178507` [UNINOMIAL] Himalaya
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Calyx
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [BINOMIAL] Melandrium batangense
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Isparta
- `pensoft:zookeys.1258.168452` [BINOMIAL] Monomicrocaryon euglenivorum
- `pensoft:mycokeys.128.178090` [UNINOMIAL] Sydowia
- `pensoft:phytokeys.270.174879` [INFRAGENERIC] Impatiens subgen. Impatiens
- `pensoft:bdj.12.e116039` [UNINOMIAL] Kalyptorhynchia
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:zookeys.1210.125611` [UNINOMIAL] Polhemus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Tanzania
- `pensoft:zookeys.1216.128080` [ABBREVIATED] The latellai

## False negatives (30 of 2330 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Doa
- `pensoft:bdj.14.e161845` [BINOMIAL] Nutallochiton martiali
- `pensoft:bdj.12.e118010` [BINOMIAL] Ephippigerida rosae
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ornata
- `pensoft:mycokeys.110.134132` [UNINOMIAL] cushion
- `pensoft:bdj.14.e186195` [UNINOMIAL] crustacea
- `pensoft:zookeys.1279.188050` [BINOMIAL] Achalinus quangi
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Saccharinae
- `pensoft:mycokeys.124.172775` [UNINOMIAL] Cavernicolarum
- `pensoft:bdj.14.e180342` [UNINOMIAL] Hieracium
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Cyclorrhapha
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Mortierellomycotina
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Teredorus
- `pensoft:zookeys.1225.125030` [UNINOMIAL] (Armadillidium)
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anemina euscaphys
- `pensoft:zookeys.1214.132950` [UNINOMIAL] Harpaticoida
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Daldinia kretschmaroides
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Hypocreales
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Pestalotioid
- `pensoft:zookeys.1275.178507` [UNINOMIAL] deccanensis
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Longifiles
- `pensoft:zookeys.1265.168108` [UNINOMIAL] elpidius
- `pensoft:phytokeys.257.153202` [ABBREVIATED] Silene sect. Longitubulosae
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Acari
- `pensoft:zookeys.1258.168452` [UNINOMIAL] Ciliophora
- `pensoft:mycokeys.128.178090` [UNINOMIAL] Xylariomycetidae
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens nushanensis
- `pensoft:mycokeys.134.187344` [UNINOMIAL] sensu
- `pensoft:zookeys.1210.125611` [UNINOMIAL] hainanica
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Cynometra
