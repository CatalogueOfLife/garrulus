# pipeline-base-final4 on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-06

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `8a4383ac592bb5e1eb2e7d48564ee6a0f96eb0485de3ea5bc19e9424d99bc20d`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2008 recorded false positives, 500 of 2465 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8715 | 2008 | 2465 | 0.813 | 0.780 | 0.796 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2244 | 479 | 789 | 0.824 | 0.740 | 0.780 |
| &nbsp;&nbsp;kind:BINOMIAL | 3848 | 1133 | 912 | 0.773 | 0.808 | 0.790 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 4 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 152 | 101 | 64 | 0.601 | 0.704 | 0.648 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2471 | 291 | 700 | 0.895 | 0.779 | 0.833 |
| &nbsp;&nbsp;lang:en | 7606 | 1726 | 2107 | 0.815 | 0.783 | 0.799 |
| &nbsp;&nbsp;lang:und | 1109 | 282 | 358 | 0.797 | 0.756 | 0.776 |
| acts | 284 | 155 | 21 | 0.647 | 0.931 | 0.763 |
| contexts | 266 | 463 | 1275 | 0.365 | 0.173 | 0.234 |
| main subject | 406 | 502 | 39 | 0.447 | 0.912 | 0.600 |

## False positives (30 of 2008 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Heterogynis
- `pensoft:bdj.12.e118010` [BINOMIAL] Orthoptera families
- `pensoft:bdj.14.e191590` [UNINOMIAL] Canis
- `pensoft:zookeys.1196.117947` [BINOMIAL] Cyrtodactylus aravindi
- `pensoft:bdj.14.e186195` [UNINOMIAL] Antonina
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Mangaratiba
- `pensoft:bdj.12.e134521` [TRINOMIAL] Ischnochiton comptus forma isaoi
- `pensoft:mycokeys.124.172775` [INFRAGENERIC] Aspergillus subgenus Nidulantes
- `pensoft:bdj.14.e180342` [UNINOMIAL] Ceratophyllaceae
- `pensoft:zookeys.1236.145914` [BINOMIAL] Teredorus hainanensis
- `pensoft:zookeys.1225.125030` [BINOMIAL] Armadillidium colour
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anodonta euscaphys
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Hy. fuscum
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Semiorbis
- `pensoft:mycokeys.107.122026` [ABBREVIATED] Phoenix spathulata
- `pensoft:zookeys.1275.178507` [BINOMIAL] Geckoella corresponds
- `pensoft:phytokeys.251.137015` [BINOMIAL] Corolla color
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [BINOMIAL] Melandrium batangense
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Tympanomegapus
- `pensoft:zookeys.1258.168452` [ABBREVIATED] Monomicrocaryon euglenivorum
- `pensoft:bdj.12.e116039` [UNINOMIAL] Kalyptorhynchia
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:zookeys.1210.125611` [UNINOMIAL] Polhemus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Coniandreae
- `pensoft:bdj.12.e119481` [BINOMIAL] Clavicornaltica sequences
- `pensoft:zookeys.1240.151021` [ABBREVIATED] Parastenocaris halophila
- `pensoft:phytokeys.263.163711` [ABBREVIATED] Pternopetalum botrychioides
- `pensoft:phytokeys.276.181524` [ABBREVIATED] Ornithoboea maxwellii var. minutiflora

## False negatives (30 of 2465 recorded)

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
- `pensoft:bdj.14.e180342` [UNINOMIAL] Allium
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Cyclorrhapha
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Mortierellomycotina
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Metrodolrinae
- `pensoft:zookeys.1225.125030` [UNINOMIAL] (Armadillidium)
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anemina euscaphys
- `pensoft:zookeys.1214.132950` [UNINOMIAL] Harpaticoida
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Daldinia kretschmaroides
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Hypocrea
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Pestalotioid
- `pensoft:zookeys.1275.178507` [BINOMIAL] Cyrtodactylus (Geckoella) nebulosus
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Agapetes
- `pensoft:zookeys.1265.168108` [UNINOMIAL] elpidius
- `pensoft:phytokeys.257.153202` [ABBREVIATED] Silene sect. Longitubulosae
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Acari
- `pensoft:zookeys.1258.168452` [ABBREVIATED] Monomicrocaryon euglenivorum euglenivorum
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens nushanensis
- `pensoft:mycokeys.134.187344` [UNINOMIAL] sensu
- `pensoft:zookeys.1210.125611` [UNINOMIAL] hainanica
- `pensoft:phytokeys.280.206680` [BINOMIAL] Combretum schumannii
