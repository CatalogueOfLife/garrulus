# pipeline-evidence-p6 on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `2d645abfa2d3c48f48dc2ca7288dc33eeae7175fb9e65c9da80119708ed14987`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2527 recorded false positives, 500 of 2219 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8988 | 2527 | 2219 | 0.781 | 0.802 | 0.791 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2252 | 577 | 792 | 0.796 | 0.740 | 0.767 |
| &nbsp;&nbsp;kind:BINOMIAL | 3939 | 1119 | 821 | 0.779 | 0.828 | 0.802 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 39 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 159 | 93 | 73 | 0.631 | 0.685 | 0.657 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2638 | 699 | 533 | 0.791 | 0.832 | 0.811 |
| &nbsp;&nbsp;lang:en | 7853 | 2176 | 1887 | 0.783 | 0.806 | 0.794 |
| &nbsp;&nbsp;lang:und | 1135 | 351 | 332 | 0.764 | 0.774 | 0.769 |
| acts | 285 | 178 | 20 | 0.616 | 0.934 | 0.742 |
| contexts | 266 | 481 | 1275 | 0.356 | 0.173 | 0.233 |
| main subject | 417 | 536 | 28 | 0.438 | 0.937 | 0.597 |

## False positives (30 of 2527 recorded)

- `pensoft:zookeys.1291.204651` [BINOMIAL] Bayesian inference
- `pensoft:bdj.12.e118010` [UNINOMIAL] Linnaeus
- `pensoft:bdj.14.e191590` [TRINOMIAL] Canis aureus moreoticus
- `pensoft:mycokeys.110.134132` [BINOMIAL] Bayesian inference
- `pensoft:bdj.14.e186195` [UNINOMIAL] Ilaria
- `pensoft:zookeys.1279.188050` [UNINOMIAL] Dorsum
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Brazilian
- `pensoft:bdj.12.e134521` [BINOMIAL] Ischnochiton (Ischnochiton) boninensis
- `pensoft:mycokeys.124.172775` [INFRAGENERIC] Aspergillus subgenus Nidulantes
- `pensoft:bdj.14.e180342` [UNINOMIAL] Ceratophyllaceae
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Unveiling
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Illumina
- `pensoft:zookeys.1225.125030` [UNINOMIAL] Armadillidium
- `pensoft:zookeys.1268.173464` [BINOMIAL] Cristaria recorded
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Hy. fuscum
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Viride
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Hainan
- `pensoft:zookeys.1275.178507` [UNINOMIAL] Himalaya
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Yunnan
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [BINOMIAL] Calyx tubular-clavate
- `pensoft:zookeys.1232.142699` [BINOMIAL] The holotype
- `pensoft:zookeys.1258.168452` [BINOMIAL] Monomicrocaryon euglenivorum
- `pensoft:mycokeys.128.178090` [UNINOMIAL] Yunnan
- `pensoft:phytokeys.270.174879` [INFRAGENERIC] Impatiens subgen. Impatiens
- `pensoft:bdj.12.e116039` [UNINOMIAL] Kalyptorhynchia
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:zookeys.1210.125611` [UNINOMIAL] Polhemus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Tanzania

## False negatives (30 of 2219 recorded)

- `pensoft:zookeys.1291.204651` [BINOMIAL] Rhodoneura terminalis
- `pensoft:bdj.14.e161845` [BINOMIAL] Nutallochiton martiali
- `pensoft:bdj.12.e118010` [BINOMIAL] Ephippigerida rosae
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ornata
- `pensoft:mycokeys.110.134132` [UNINOMIAL] cushion
- `pensoft:bdj.14.e186195` [UNINOMIAL] crustacea
- `pensoft:zookeys.1279.188050` [BINOMIAL] Achalinus quangi
- `pensoft:mycokeys.124.172775` [UNINOMIAL] Cavernicolarum
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Cyclorrhapha
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Podia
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
- `pensoft:zookeys.1258.168452` [UNINOMIAL] Hypotricha
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens nushanensis
- `pensoft:mycokeys.134.187344` [UNINOMIAL] sensu
- `pensoft:zookeys.1210.125611` [UNINOMIAL] hainanica
- `pensoft:phytokeys.280.206680` [BINOMIAL] Combretum schumannii
- `pensoft:bdj.12.e119481` [UNINOMIAL] mataikanensis
- `pensoft:zookeys.1216.128080` [UNINOMIAL] Polydesmida
- `pensoft:zookeys.1240.151021` [UNINOMIAL] Harpacticoida
