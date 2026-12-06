# pipeline-base-final3 on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-06

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `cea3e8b1347c3ef89da7e6bc84577993291a5f7afaf3315f80c8d7f7bfb77bf9`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2135 recorded false positives, 500 of 2318 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8862 | 2135 | 2318 | 0.806 | 0.793 | 0.799 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2273 | 484 | 760 | 0.824 | 0.749 | 0.785 |
| &nbsp;&nbsp;kind:BINOMIAL | 3853 | 1171 | 907 | 0.767 | 0.809 | 0.788 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 5 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 151 | 104 | 65 | 0.592 | 0.699 | 0.641 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2585 | 371 | 586 | 0.874 | 0.815 | 0.844 |
| &nbsp;&nbsp;lang:en | 7724 | 1845 | 1989 | 0.807 | 0.795 | 0.801 |
| &nbsp;&nbsp;lang:und | 1138 | 290 | 329 | 0.797 | 0.776 | 0.786 |
| acts | 285 | 157 | 20 | 0.645 | 0.934 | 0.763 |
| contexts | 266 | 474 | 1275 | 0.359 | 0.173 | 0.233 |
| main subject | 410 | 492 | 35 | 0.455 | 0.921 | 0.609 |

## False positives (30 of 2135 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Apoditrysia
- `pensoft:bdj.14.e161845` [BINOMIAL] Obis biodiversity
- `pensoft:bdj.12.e118010` [BINOMIAL] Orthoptera families
- `pensoft:bdj.14.e191590` [UNINOMIAL] Canis
- `pensoft:zookeys.1196.117947` [BINOMIAL] Cyrtodactylus aravindi
- `pensoft:mycokeys.110.134132` [BINOMIAL] Coleopteran larvae
- `pensoft:bdj.14.e186195` [UNINOMIAL] Antonina
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Lapa
- `pensoft:bdj.12.e134521` [TRINOMIAL] Ischnochiton comptus forma isaoi
- `pensoft:mycokeys.124.172775` [INFRAGENERIC] Aspergillus subgenus Circumdati
- `pensoft:bdj.14.e180342` [UNINOMIAL] Ceratophyllaceae
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Ozimek
- `pensoft:zookeys.1236.145914` [BINOMIAL] Teredorus hainanensis
- `pensoft:zookeys.1225.125030` [BINOMIAL] Armadillidium colour
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anodonta euscaphys
- `pensoft:mycokeys.123.160960` [BINOMIAL] Daldinia fungi
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Viride
- `pensoft:mycokeys.107.122026` [BINOMIAL] Pestalotiopsis fungi
- `pensoft:zookeys.1275.178507` [BINOMIAL] Geckoella corresponds
- `pensoft:phytokeys.251.137015` [BINOMIAL] Corolla color
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [BINOMIAL] Melandrium batangense
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Isparta
- `pensoft:zookeys.1258.168452` [ABBREVIATED] Monomicrocaryon euglenivorum
- `pensoft:bdj.12.e116039` [UNINOMIAL] Kalyptorhynchia
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:zookeys.1210.125611` [UNINOMIAL] Polhemus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Tanzania
- `pensoft:bdj.12.e119481` [BINOMIAL] Clavicornaltica sequences

## False negatives (30 of 2318 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Doa
- `pensoft:bdj.12.e118010` [BINOMIAL] Ephippigerida rosae
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ornata
- `pensoft:mycokeys.110.134132` [UNINOMIAL] cushion
- `pensoft:bdj.14.e186195` [UNINOMIAL] crustacea
- `pensoft:zookeys.1279.188050` [BINOMIAL] Achalinus quangi
- `pensoft:mycokeys.124.172775` [UNINOMIAL] Nigri
- `pensoft:bdj.14.e180342` [UNINOMIAL] Allium
- `pensoft:zookeys.1244.146861` [BINOMIAL] Anevrina thoracica
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Podia
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Metrodolrinae
- `pensoft:zookeys.1225.125030` [UNINOMIAL] (Armadillidium)
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anemina euscaphys
- `pensoft:zookeys.1214.132950` [UNINOMIAL] Harpaticoida
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Daldinia kretschmaroides
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Hypocreales
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Pestalotioid
- `pensoft:zookeys.1275.178507` [BINOMIAL] Cyrtodactylus (Geckoella) nebulosus
- `pensoft:phytokeys.251.137015` [TRINOMIAL] Agapetes ser. Longifiles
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
