# remote:http://localhost:18096-prod on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-06

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `5af6db8ca514bbf0581f1e77a241a66cb2bca27f2c3b550bc6e7b1deba92297c`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2170 recorded false positives, 500 of 2398 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8782 | 2170 | 2398 | 0.802 | 0.786 | 0.794 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2276 | 416 | 757 | 0.845 | 0.750 | 0.795 |
| &nbsp;&nbsp;kind:BINOMIAL | 3851 | 1199 | 909 | 0.763 | 0.809 | 0.785 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 1 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 126 | 100 | 90 | 0.558 | 0.583 | 0.570 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2529 | 454 | 642 | 0.848 | 0.798 | 0.822 |
| &nbsp;&nbsp;lang:en | 7653 | 1860 | 2060 | 0.804 | 0.788 | 0.796 |
| &nbsp;&nbsp;lang:und | 1129 | 310 | 338 | 0.785 | 0.770 | 0.777 |
| acts | 283 | 151 | 22 | 0.652 | 0.928 | 0.766 |
| contexts | 266 | 467 | 1275 | 0.363 | 0.173 | 0.234 |
| main subject | 402 | 504 | 43 | 0.444 | 0.903 | 0.595 |

## False positives (30 of 2170 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Apoditrysia
- `pensoft:bdj.14.e161845` [BINOMIAL] Obis biodiversity
- `pensoft:bdj.12.e118010` [BINOMIAL] Orthoptera families
- `pensoft:bdj.14.e191590` [UNINOMIAL] Canis
- `pensoft:zookeys.1196.117947` [UNINOMIAL] Hemidactylus
- `pensoft:mycokeys.110.134132` [BINOMIAL] Coleopteran larvae
- `pensoft:bdj.14.e186195` [UNINOMIAL] Antonina
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Lapa
- `pensoft:bdj.12.e134521` [UNINOMIAL] Takara
- `pensoft:mycokeys.124.172775` [BINOMIAL] Hainan sandy
- `pensoft:bdj.14.e180342` [UNINOMIAL] Lazarina
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Zetterstedt
- `pensoft:zookeys.1236.145914` [BINOMIAL] Teredorus hainanensis
- `pensoft:zookeys.1225.125030` [BINOMIAL] Armadillidium colour
- `pensoft:zookeys.1268.173464` [BINOMIAL] Anodonta euscaphys
- `pensoft:mycokeys.123.160960` [BINOMIAL] Maximum parsimony
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Semiorbis
- `pensoft:mycokeys.107.122026` [BINOMIAL] Pestalotiopsis fungi
- `pensoft:zookeys.1275.178507` [BINOMIAL] Geckoella corresponds
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Sanjappa
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [BINOMIAL] Melandrium batangense
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Isparta
- `pensoft:zookeys.1258.168452` [ABBREVIATED] Monomicrocaryon euglenivorum
- `pensoft:mycokeys.128.178090` [UNINOMIAL] Yunnan
- `pensoft:bdj.12.e116039` [UNINOMIAL] Murina
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:zookeys.1210.125611` [UNINOMIAL] Polhemus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Coniandreae

## False negatives (30 of 2398 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Doa
- `pensoft:bdj.14.e161845` [UNINOMIAL] Chiton
- `pensoft:bdj.12.e118010` [BINOMIAL] Ephippigerida rosae
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ornata
- `pensoft:mycokeys.110.134132` [UNINOMIAL] Hypocreales
- `pensoft:bdj.14.e186195` [UNINOMIAL] crustacea
- `pensoft:zookeys.1279.188050` [BINOMIAL] Achalinus quangi
- `pensoft:bdj.12.e134521` [UNINOMIAL] Chiton
- `pensoft:mycokeys.124.172775` [UNINOMIAL] Nigri
- `pensoft:bdj.14.e180342` [UNINOMIAL] Allium
- `pensoft:zookeys.1244.146861` [BINOMIAL] Anevrina thoracica
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Mortierellomycotina
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Metrodolrinae
- `pensoft:zookeys.1225.125030` [UNINOMIAL] (Armadillidium)
- `pensoft:zookeys.1268.173464` [UNINOMIAL] Cristariina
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
- `pensoft:phytokeys.270.174879` [UNINOMIAL] Impatiens
- `pensoft:bdj.12.e116039` [UNINOMIAL] Cnidaria
- `pensoft:mycokeys.134.187344` [UNINOMIAL] sensu
- `pensoft:zookeys.1210.125611` [UNINOMIAL] hainanica
- `pensoft:phytokeys.280.206680` [BINOMIAL] Combretum schumannii
