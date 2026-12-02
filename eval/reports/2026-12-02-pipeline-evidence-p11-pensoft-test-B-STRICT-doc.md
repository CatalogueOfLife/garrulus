# pipeline-evidence-p11 on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `efd874493a26af035f8149b50a664fa301c4419d074a585f454623ab5b6288cd`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2066 recorded false positives, 500 of 2436 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8771 | 2066 | 2436 | 0.809 | 0.783 | 0.796 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2245 | 568 | 799 | 0.798 | 0.738 | 0.767 |
| &nbsp;&nbsp;kind:BINOMIAL | 3901 | 1059 | 859 | 0.786 | 0.820 | 0.803 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 21 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 156 | 84 | 76 | 0.650 | 0.672 | 0.661 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2469 | 334 | 702 | 0.881 | 0.779 | 0.827 |
| &nbsp;&nbsp;lang:en | 7684 | 1783 | 2056 | 0.812 | 0.789 | 0.800 |
| &nbsp;&nbsp;lang:und | 1087 | 283 | 380 | 0.793 | 0.741 | 0.766 |
| acts | 285 | 177 | 20 | 0.617 | 0.934 | 0.743 |
| contexts | 266 | 474 | 1275 | 0.359 | 0.173 | 0.233 |
| main subject | 416 | 513 | 29 | 0.448 | 0.935 | 0.606 |

## False positives (30 of 2066 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Heterogynis
- `pensoft:bdj.12.e118010` [UNINOMIAL] Platystolus
- `pensoft:bdj.14.e191590` [TRINOMIAL] Canis aureus moreoticus
- `pensoft:mycokeys.110.134132` [BINOMIAL] Wang tris
- `pensoft:bdj.12.e134521` [BINOMIAL] Ischnochiton (Ischnochiton) boninensis
- `pensoft:mycokeys.124.172775` [INFRAGENERIC] Aspergillus subgenus Nidulantes
- `pensoft:bdj.14.e180342` [UNINOMIAL] Ceratophyllaceae
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Oceania
- `pensoft:zookeys.1236.145914` [BINOMIAL] Teredorus hainanensis
- `pensoft:zookeys.1225.125030` [UNINOMIAL] Armadillidium
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anemina arcaeformi
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Hy. fuscum
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Semiorbis
- `pensoft:mycokeys.107.122026` [ABBREVIATED] Phoenix spathulata
- `pensoft:zookeys.1275.178507` [ABBREVIATED] C. (Geckoella) nebulosus
- `pensoft:phytokeys.251.137015` [BINOMIAL] Agapetes lihengiana
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [BINOMIAL] Melandrium batangense
- `pensoft:zookeys.1232.142699` [BINOMIAL] The holotype
- `pensoft:zookeys.1258.168452` [BINOMIAL] Monomicrocaryon now
- `pensoft:phytokeys.270.174879` [INFRAGENERIC] Impatiens subgen. Impatiens
- `pensoft:bdj.12.e116039` [UNINOMIAL] Kalyptorhynchia
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Coniandreae
- `pensoft:zookeys.1216.128080` [ABBREVIATED] The latellai
- `pensoft:zookeys.1240.151021` [ABBREVIATED] Praecoxa halophila
- `pensoft:phytokeys.263.163711` [ABBREVIATED] Pternopetalum botrychioides
- `pensoft:phytokeys.276.181524` [ABBREVIATED] Ornithoboea maxwellii var. minutiflora
- `pensoft:phytokeys.257.147262` [UNINOMIAL] Plantae

## False negatives (30 of 2436 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Heliocosmidae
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
