# pipeline-evidence-p2 on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `95efb22c01cd207aeea040bcb76d64e00f0f7155130cf4bfb25f52d8bf4878c9`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2191 recorded false positives, 500 of 2283 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8924 | 2191 | 2283 | 0.803 | 0.796 | 0.800 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2246 | 487 | 798 | 0.822 | 0.738 | 0.778 |
| &nbsp;&nbsp;kind:BINOMIAL | 3930 | 1071 | 830 | 0.786 | 0.826 | 0.805 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 34 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 157 | 89 | 75 | 0.638 | 0.677 | 0.657 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2591 | 510 | 580 | 0.836 | 0.817 | 0.826 |
| &nbsp;&nbsp;lang:en | 7793 | 1871 | 1947 | 0.806 | 0.800 | 0.803 |
| &nbsp;&nbsp;lang:und | 1131 | 320 | 336 | 0.779 | 0.771 | 0.775 |
| acts | 285 | 166 | 20 | 0.632 | 0.934 | 0.754 |
| contexts | 266 | 475 | 1275 | 0.359 | 0.173 | 0.233 |
| main subject | 417 | 516 | 28 | 0.447 | 0.937 | 0.605 |

## False positives (30 of 2191 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Multigene
- `pensoft:bdj.12.e118010` [UNINOMIAL] Platystolus
- `pensoft:bdj.14.e191590` [UNINOMIAL] Bulgarica
- `pensoft:mycokeys.110.134132` [BINOMIAL] Wang tris
- `pensoft:bdj.14.e186195` [UNINOMIAL] Ilaria
- `pensoft:zookeys.1279.188050` [UNINOMIAL] Dorsum
- `pensoft:bdj.12.e134521` [BINOMIAL] Ischnochiton (Ischnochiton) boninensis
- `pensoft:mycokeys.124.172775` [INFRAGENERIC] Aspergillus subgenus Nidulantes
- `pensoft:bdj.14.e180342` [UNINOMIAL] Europaea
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Oceania
- `pensoft:zookeys.1236.145914` [BINOMIAL] Teredorus hainanensis
- `pensoft:zookeys.1225.125030` [UNINOMIAL] Armadillidium
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anemina arcaeformi
- `pensoft:zookeys.1214.132950` [UNINOMIAL] Caleta
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Hy. fuscum
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Semiorbis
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
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Socotra
- `pensoft:bdj.12.e119481` [UNINOMIAL] Kuala

## False negatives (30 of 2283 recorded)

- `pensoft:zookeys.1291.204651` [BINOMIAL] Rhodoneura terminalis
- `pensoft:bdj.14.e161845` [BINOMIAL] Nutallochiton martiali
- `pensoft:bdj.12.e118010` [BINOMIAL] Ephippigerida rosae
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ornata
- `pensoft:mycokeys.110.134132` [UNINOMIAL] Hypocreales
- `pensoft:bdj.14.e186195` [UNINOMIAL] crustacea
- `pensoft:zookeys.1279.188050` [BINOMIAL] Achalinus quangi
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Saccharinae
- `pensoft:mycokeys.124.172775` [UNINOMIAL] Cavernicolarum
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
- `pensoft:zookeys.1258.168452` [UNINOMIAL] Hypotricha
- `pensoft:mycokeys.128.178090` [UNINOMIAL] Xylariomycetidae
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens nushanensis
- `pensoft:mycokeys.134.187344` [UNINOMIAL] sensu
- `pensoft:zookeys.1210.125611` [UNINOMIAL] hainanica
- `pensoft:phytokeys.280.206680` [BINOMIAL] Combretum schumannii
- `pensoft:bdj.12.e119481` [UNINOMIAL] mataikanensis
