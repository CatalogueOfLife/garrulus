# pipeline-base-final on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `5faa28c247cc5313410c1978a2add17a83b924c9ddfec44360171ba8b67bd512`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2277 recorded false positives, 500 of 2310 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8897 | 2277 | 2310 | 0.796 | 0.794 | 0.795 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2287 | 487 | 757 | 0.824 | 0.751 | 0.786 |
| &nbsp;&nbsp;kind:BINOMIAL | 3858 | 1208 | 902 | 0.762 | 0.811 | 0.785 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 15 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 152 | 102 | 80 | 0.598 | 0.655 | 0.626 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2600 | 465 | 571 | 0.848 | 0.820 | 0.834 |
| &nbsp;&nbsp;lang:en | 7755 | 1969 | 1985 | 0.798 | 0.796 | 0.797 |
| &nbsp;&nbsp;lang:und | 1142 | 308 | 325 | 0.788 | 0.778 | 0.783 |
| acts | 283 | 155 | 22 | 0.646 | 0.928 | 0.762 |
| contexts | 266 | 474 | 1275 | 0.359 | 0.173 | 0.233 |
| main subject | 410 | 505 | 35 | 0.448 | 0.921 | 0.603 |

## False positives (30 of 2277 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Apoditrysia
- `pensoft:bdj.14.e161845` [BINOMIAL] Obis biodiversity
- `pensoft:bdj.12.e118010` [UNINOMIAL] Inbio
- `pensoft:bdj.14.e191590` [UNINOMIAL] Canis
- `pensoft:zookeys.1196.117947` [BINOMIAL] Cyrtodactylus aravindi
- `pensoft:mycokeys.110.134132` [BINOMIAL] Coleopteran larvae
- `pensoft:bdj.14.e186195` [UNINOMIAL] Ilaria
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Mangaratiba
- `pensoft:bdj.12.e134521` [BINOMIAL] Ischnochiton ( Ischnochiton) zebrinus
- `pensoft:mycokeys.124.172775` [UNINOMIAL] Nidulantes
- `pensoft:bdj.14.e180342` [UNINOMIAL] Lazarina
- `pensoft:zookeys.1236.145914` [BINOMIAL] Teredorus hainanensis
- `pensoft:zookeys.1225.125030` [BINOMIAL] Armadillidium colour
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anodonta euscaphys
- `pensoft:mycokeys.123.160960` [BINOMIAL] Daldinia fungi
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Viride
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Hainan
- `pensoft:zookeys.1275.178507` [BINOMIAL] Geckoella corresponds
- `pensoft:phytokeys.251.137015` [BINOMIAL] Corolla color
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [BINOMIAL] Silene taxa
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Isparta
- `pensoft:zookeys.1258.168452` [ABBREVIATED] Monomicrocaryon euglenivorum
- `pensoft:bdj.12.e116039` [UNINOMIAL] Kalyptorhynchia
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:zookeys.1210.125611` [UNINOMIAL] Polhemus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Coniandreae
- `pensoft:bdj.12.e119481` [BINOMIAL] Clavicornaltica sequences
- `pensoft:zookeys.1240.151021` [ABBREVIATED] Parastenocaris halophila

## False negatives (30 of 2310 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Doa
- `pensoft:bdj.12.e118010` [BINOMIAL] Ephippigerida rosae
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ornata
- `pensoft:mycokeys.110.134132` [UNINOMIAL] cushion
- `pensoft:bdj.14.e186195` [UNINOMIAL] crustacea
- `pensoft:zookeys.1279.188050` [BINOMIAL] Achalinus quangi
- `pensoft:mycokeys.124.172775` [UNINOMIAL] (Nidulantes)
- `pensoft:bdj.14.e180342` [UNINOMIAL] Allium
- `pensoft:zookeys.1244.146861` [BINOMIAL] Anevrina thoracica
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Podia
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Metrodolrinae
- `pensoft:zookeys.1225.125030` [UNINOMIAL] (Armadillidium)
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anemina euscaphys
- `pensoft:zookeys.1214.132950` [UNINOMIAL] Harpaticoida
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Daldinia kretschmaroides
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Hypocrea
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Pestalotioid
- `pensoft:zookeys.1275.178507` [BINOMIAL] Cyrtodactylus (Geckoella) nebulosus
- `pensoft:phytokeys.251.137015` [TRINOMIAL] Agapetes ser. Longifiles
- `pensoft:zookeys.1265.168108` [UNINOMIAL] elpidius
- `pensoft:phytokeys.257.153202` [ABBREVIATED] Silene sect. Longitubulosae
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Acari
- `pensoft:zookeys.1258.168452` [ABBREVIATED] Monomicrocaryon euglenivorum euglenivorum
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens nushanensis
- `pensoft:bdj.12.e116039` [UNINOMIAL] Cnidaria
- `pensoft:mycokeys.134.187344` [UNINOMIAL] sensu
- `pensoft:zookeys.1210.125611` [UNINOMIAL] hainanica
- `pensoft:phytokeys.280.206680` [BINOMIAL] Combretum schumannii
- `pensoft:bdj.12.e119481` [UNINOMIAL] mataikanensis
- `pensoft:zookeys.1216.128080` [UNINOMIAL] Paraterga
