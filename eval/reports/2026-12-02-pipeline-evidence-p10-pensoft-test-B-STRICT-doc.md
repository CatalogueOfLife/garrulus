# pipeline-evidence-p10 on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `3edf93b68c3ad91b6eb4e2fc2516baf6ce3bf4afe619242e18210cbd484d52d5`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2051 recorded false positives, 500 of 2421 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8786 | 2051 | 2421 | 0.811 | 0.784 | 0.797 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2245 | 568 | 799 | 0.798 | 0.738 | 0.767 |
| &nbsp;&nbsp;kind:BINOMIAL | 3917 | 1044 | 843 | 0.790 | 0.823 | 0.806 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 21 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 156 | 89 | 76 | 0.637 | 0.672 | 0.654 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2468 | 329 | 703 | 0.882 | 0.778 | 0.827 |
| &nbsp;&nbsp;lang:en | 7697 | 1776 | 2043 | 0.813 | 0.790 | 0.801 |
| &nbsp;&nbsp;lang:und | 1089 | 275 | 378 | 0.798 | 0.742 | 0.769 |
| acts | 284 | 177 | 21 | 0.616 | 0.931 | 0.742 |
| contexts | 266 | 471 | 1275 | 0.361 | 0.173 | 0.234 |
| main subject | 416 | 523 | 29 | 0.443 | 0.935 | 0.601 |

## False positives (30 of 2051 recorded)

- `pensoft:zookeys.1291.204651` [BINOMIAL] Bayesian inference
- `pensoft:bdj.12.e118010` [UNINOMIAL] Platystolus
- `pensoft:bdj.14.e191590` [TRINOMIAL] Canis aureus moreoticus
- `pensoft:mycokeys.110.134132` [BINOMIAL] Wang tris
- `pensoft:bdj.12.e134521` [BINOMIAL] Ischnochiton (Ischnochiton) boninensis
- `pensoft:mycokeys.124.172775` [INFRAGENERIC] Aspergillus subgenus Nidulantes
- `pensoft:bdj.14.e180342` [UNINOMIAL] Ceratophyllaceae
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Oceania
- `pensoft:zookeys.1236.145914` [BINOMIAL] Teredorus hainanensis
- `pensoft:zookeys.1225.125030` [UNINOMIAL] Armadillidium
- `pensoft:zookeys.1268.173464` [BINOMIAL] Sinanodonta schrenkii
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Hy. fuscum
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Semiorbis
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Hainan
- `pensoft:zookeys.1275.178507` [ABBREVIATED] C. (Geckoella) nebulosus
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Calyx
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [BINOMIAL] Melandrium batangense
- `pensoft:zookeys.1232.142699` [BINOMIAL] The holotype
- `pensoft:zookeys.1258.168452` [BINOMIAL] Monomicrocaryon euglenivorum
- `pensoft:phytokeys.270.174879` [INFRAGENERIC] Impatiens subgen. Impatiens
- `pensoft:bdj.12.e116039` [UNINOMIAL] Xenoturbellida
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Coniandreae
- `pensoft:zookeys.1216.128080` [ABBREVIATED] The latellai
- `pensoft:zookeys.1240.151021` [ABBREVIATED] Praecoxa halophila
- `pensoft:phytokeys.263.163711` [ABBREVIATED] Pternopetalum botrychioides
- `pensoft:phytokeys.276.181524` [ABBREVIATED] Ornithoboea maxwellii var. minutiflora
- `pensoft:phytokeys.257.147262` [UNINOMIAL] Plantae

## False negatives (30 of 2421 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Doa
- `pensoft:bdj.14.e161845` [BINOMIAL] Nutallochiton martiali
- `pensoft:bdj.12.e118010` [BINOMIAL] Ephippigerida rosae
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ornata
- `pensoft:mycokeys.110.134132` [UNINOMIAL] cushion
- `pensoft:bdj.14.e186195` [UNINOMIAL] crustacea
- `pensoft:zookeys.1279.188050` [BINOMIAL] Achalinus quangi
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Saccharinae
- `pensoft:bdj.12.e134521` [UNINOMIAL] Chiton
- `pensoft:mycokeys.124.172775` [UNINOMIAL] Cavernicolarum
- `pensoft:bdj.14.e180342` [UNINOMIAL] Hieracium
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Cyclorrhapha
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Mortierellomycotina
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Metrodolrinae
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
