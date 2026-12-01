# pipeline-shape-p1b on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-01

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `4146fa856e28d22e6df8161b437ca961301fbaac2e4015776948d1e37bf2bb05`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2134 recorded false positives, 500 of 2759 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8448 | 2134 | 2759 | 0.798 | 0.754 | 0.775 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2245 | 497 | 799 | 0.819 | 0.738 | 0.776 |
| &nbsp;&nbsp;kind:BINOMIAL | 3885 | 1089 | 875 | 0.781 | 0.816 | 0.798 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 27 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 153 | 92 | 79 | 0.624 | 0.659 | 0.642 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2165 | 429 | 1006 | 0.835 | 0.683 | 0.751 |
| &nbsp;&nbsp;lang:en | 7366 | 1803 | 2374 | 0.803 | 0.756 | 0.779 |
| &nbsp;&nbsp;lang:und | 1082 | 331 | 385 | 0.766 | 0.738 | 0.751 |
| acts | 283 | 164 | 22 | 0.633 | 0.928 | 0.753 |
| contexts | 266 | 462 | 1275 | 0.365 | 0.173 | 0.234 |
| main subject | 415 | 507 | 30 | 0.450 | 0.933 | 0.607 |

## False positives (30 of 2134 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Lepidopteran
- `pensoft:bdj.14.e161845` [UNINOMIAL] Molina
- `pensoft:bdj.12.e118010` [UNINOMIAL] Pina
- `pensoft:bdj.14.e191590` [UNINOMIAL] Linnaeus
- `pensoft:mycokeys.110.134132` [BINOMIAL] Wang tris
- `pensoft:bdj.14.e186195` [UNINOMIAL] Antonina
- `pensoft:bdj.12.e134521` [BINOMIAL] Ischnochiton (Ischnochiton) boninensis
- `pensoft:mycokeys.124.172775` [BINOMIAL] Hainan sandy
- `pensoft:bdj.14.e180342` [UNINOMIAL] Lazarina
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Zetterstedt
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Hainan
- `pensoft:zookeys.1268.173464` [UNINOMIAL] Mongolia
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Hy. fuscum
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Semiorbis
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Hainan
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Yunnan
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [BINOMIAL] Calyx tubular-clavate
- `pensoft:zookeys.1232.142699` [BINOMIAL] The holotype
- `pensoft:zookeys.1258.168452` [BINOMIAL] Monomicrocaryon now
- `pensoft:mycokeys.128.178090` [UNINOMIAL] Yunnan
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens one
- `pensoft:bdj.12.e116039` [UNINOMIAL] Murina
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:zookeys.1210.125611` [UNINOMIAL] Polhemus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Tanzania
- `pensoft:zookeys.1216.128080` [ABBREVIATED] The latellai
- `pensoft:zookeys.1240.151021` [ABBREVIATED] Praecoxa halophila
- `pensoft:phytokeys.263.163711` [ABBREVIATED] Pternopetalum botrychioides

## False negatives (30 of 2759 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Heliocosmidae
- `pensoft:bdj.14.e161845` [UNINOMIAL] Chaetopleura
- `pensoft:bdj.12.e118010` [BINOMIAL] Ephippigerida rosae
- `pensoft:bdj.14.e191590` [UNINOMIAL] Amorpha
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ornata
- `pensoft:mycokeys.110.134132` [UNINOMIAL] Hypocreales
- `pensoft:bdj.14.e186195` [UNINOMIAL] crustacea
- `pensoft:zookeys.1279.188050` [BINOMIAL] Achalinus quangi
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Andropogoneae
- `pensoft:bdj.12.e134521` [UNINOMIAL] Lepidozona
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
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Pestalotioid
- `pensoft:zookeys.1275.178507` [UNINOMIAL] deccanensis
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Longifiles
- `pensoft:zookeys.1265.168108` [UNINOMIAL] elpidius
- `pensoft:phytokeys.257.153202` [ABBREVIATED] Silene sect. Longitubulosae
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Acari
- `pensoft:zookeys.1258.168452` [UNINOMIAL] Hypotricha
- `pensoft:mycokeys.128.178090` [UNINOMIAL] Cainia
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens nushanensis
