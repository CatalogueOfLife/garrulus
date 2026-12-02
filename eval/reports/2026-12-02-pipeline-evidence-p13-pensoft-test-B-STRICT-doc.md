# pipeline-evidence-p13 on pensoft / test (mode B, match STRICT, document level)

Date: 2026-12-02

Documents: 196

Finder: pipeline 0.1.0-SNAPSHOT, config `aa89f38b7b9a9177fbc2f2caccd93936b7f0993896657858edcad16af33dc4d5`, dictionary `316691`

- Mode B: 196 of 200 documents converted from PDF by GROBID and scored; 4 skipped (download or conversion failed): pensoft:zookeys.1294.205145, pensoft:bdj.14.e191625, pensoft:zookeys.1294.205518, pensoft:mycokeys.141.209682.
- PDF sources: 196 from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), 0 from pensoft.net.
- The JSON keeps the first 500 error samples of each kind: 500 of 2091 recorded false positives, 500 of 2763 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 408 (BOLD_BIN 408)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 8444 | 2091 | 2763 | 0.802 | 0.753 | 0.777 |
| &nbsp;&nbsp;kind:ABBREVIATED | 2244 | 570 | 800 | 0.797 | 0.737 | 0.766 |
| &nbsp;&nbsp;kind:BINOMIAL | 3921 | 1084 | 839 | 0.783 | 0.824 | 0.803 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 17 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 157 | 92 | 75 | 0.631 | 0.677 | 0.653 |
| &nbsp;&nbsp;kind:UNINOMIAL | 2122 | 328 | 1049 | 0.866 | 0.669 | 0.755 |
| &nbsp;&nbsp;lang:en | 7420 | 1807 | 2320 | 0.804 | 0.762 | 0.782 |
| &nbsp;&nbsp;lang:und | 1024 | 284 | 443 | 0.783 | 0.698 | 0.738 |
| acts | 283 | 179 | 22 | 0.613 | 0.928 | 0.738 |
| contexts | 266 | 431 | 1275 | 0.382 | 0.173 | 0.238 |
| main subject | 412 | 456 | 33 | 0.475 | 0.926 | 0.628 |

## False positives (30 of 2091 recorded)

- `pensoft:zookeys.1291.204651` [BINOMIAL] Bayesian inference
- `pensoft:bdj.12.e118010` [UNINOMIAL] Braga
- `pensoft:bdj.14.e191590` [UNINOMIAL] Canis
- `pensoft:mycokeys.110.134132` [BINOMIAL] Wang tris
- `pensoft:bdj.14.e186195` [BINOMIAL] Zostera noltei
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Bahia
- `pensoft:bdj.12.e134521` [BINOMIAL] Ischnochiton (Ischnochiton) boninensis
- `pensoft:mycokeys.124.172775` [INFRAGENERIC] Aspergillus subgenus Nidulantes
- `pensoft:bdj.14.e180342` [UNINOMIAL] Ceratophyllaceae
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Phoridaerepresented
- `pensoft:zookeys.1236.145914` [BINOMIAL] The vertex
- `pensoft:zookeys.1225.125030` [UNINOMIAL] Armadillidium
- `pensoft:zookeys.1268.173464` [BINOMIAL] Cristaria recorded
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Hy. fuscum
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Trichosporeae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Viride
- `pensoft:mycokeys.107.122026` [ABBREVIATED] Phoenix spathulata
- `pensoft:zookeys.1275.178507` [UNINOMIAL] Indus
- `pensoft:phytokeys.251.137015` [BINOMIAL] Agapetes lihengiana
- `pensoft:zookeys.1265.168108` [ABBREVIATED] Paragomphus lacustris cerci
- `pensoft:phytokeys.257.153202` [UNINOMIAL] Repert
- `pensoft:zookeys.1232.142699` [BINOMIAL] The holotype
- `pensoft:zookeys.1258.168452` [BINOMIAL] Monomicrocaryon now
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens one
- `pensoft:bdj.12.e116039` [UNINOMIAL] Kalyptorhynchia
- `pensoft:mycokeys.134.187344` [ABBREVIATED] Rosa populinus
- `pensoft:phytokeys.280.206680` [UNINOMIAL] Tanzania
- `pensoft:bdj.12.e119481` [UNINOMIAL] U-shaped
- `pensoft:zookeys.1216.128080` [ABBREVIATED] The latellai
- `pensoft:zookeys.1240.151021` [ABBREVIATED] Praecoxa halophila

## False negatives (30 of 2763 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Heliocosmidae
- `pensoft:bdj.12.e118010` [BINOMIAL] Ephippigerida rosae
- `pensoft:zookeys.1196.117947` [UNINOMIAL] Squamata
- `pensoft:mycokeys.110.134132` [UNINOMIAL] cushion
- `pensoft:bdj.14.e186195` [UNINOMIAL] crustacea
- `pensoft:zookeys.1279.188050` [UNINOMIAL] Squamata
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Andropogoneae
- `pensoft:bdj.12.e134521` [UNINOMIAL] Polyplacophora
- `pensoft:mycokeys.124.172775` [UNINOMIAL] Cavernicolarum
- `pensoft:bdj.14.e180342` [UNINOMIAL] Hieracium
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Diptera
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Mortierellomycota
- `pensoft:zookeys.1236.145914` [UNINOMIAL] Metrodolrinae
- `pensoft:zookeys.1225.125030` [UNINOMIAL] Isopoda
- `pensoft:zookeys.1268.173464` [UNINOMIAL] Cristariina
- `pensoft:zookeys.1214.132950` [UNINOMIAL] Harpaticoida
- `pensoft:mycokeys.123.160960` [ABBREVIATED] Daldinia kretschmaroides
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Didymocarpoideae
- `pensoft:mycokeys.133.187172` [UNINOMIAL] Hypocreales
- `pensoft:mycokeys.107.122026` [UNINOMIAL] Pestalotia
- `pensoft:zookeys.1275.178507` [UNINOMIAL] Squamata
- `pensoft:phytokeys.251.137015` [UNINOMIAL] Longifiles
- `pensoft:zookeys.1265.168108` [UNINOMIAL] elpidius
- `pensoft:phytokeys.257.153202` [ABBREVIATED] Silene sect. Longitubulosae
- `pensoft:zookeys.1232.142699` [UNINOMIAL] Acari
- `pensoft:zookeys.1258.168452` [UNINOMIAL] Ciliophora
- `pensoft:mycokeys.128.178090` [UNINOMIAL] Xylariomycetidae
- `pensoft:phytokeys.270.174879` [BINOMIAL] Impatiens nushanensis
- `pensoft:mycokeys.134.187344` [UNINOMIAL] Dominikiaceae
- `pensoft:zookeys.1210.125611` [UNINOMIAL] Hemiptera
