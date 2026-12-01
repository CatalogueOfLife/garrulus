# pipeline-evidence-p8 on pensoft / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 200

Finder: pipeline 0.1.0-SNAPSHOT, config `521a392cd884b96bd497a3ece46b5a6d86a8d4d3b16610ea45b3668cd64137ff`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1786 recorded false positives, 500 of 1984 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 578 (BOLD_BIN 578)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 37211 | 1786 | 1984 | 0.954 | 0.949 | 0.952 |
| &nbsp;&nbsp;block:ABSTRACT | 1505 | 38 | 55 | 0.975 | 0.965 | 0.970 |
| &nbsp;&nbsp;block:CAPTION | 3085 | 75 | 143 | 0.976 | 0.956 | 0.966 |
| &nbsp;&nbsp;block:FOOTNOTE | 17 | 1 | 0 | 0.944 | 1.000 | 0.971 |
| &nbsp;&nbsp;block:HEADING | 1027 | 51 | 28 | 0.953 | 0.973 | 0.963 |
| &nbsp;&nbsp;block:PARAGRAPH | 20813 | 1372 | 1221 | 0.938 | 0.945 | 0.941 |
| &nbsp;&nbsp;block:TABLE_CELL | 10230 | 233 | 508 | 0.978 | 0.953 | 0.965 |
| &nbsp;&nbsp;block:TITLE | 534 | 16 | 29 | 0.971 | 0.948 | 0.960 |
| &nbsp;&nbsp;kind:ABBREVIATED | 13514 | 71 | 527 | 0.995 | 0.962 | 0.978 |
| &nbsp;&nbsp;kind:BINOMIAL | 12318 | 226 | 126 | 0.982 | 0.990 | 0.986 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 40 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 468 | 6 | 74 | 0.987 | 0.863 | 0.921 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10911 | 1443 | 1257 | 0.883 | 0.897 | 0.890 |
| &nbsp;&nbsp;lang:en | 32144 | 1613 | 1810 | 0.952 | 0.947 | 0.949 |
| &nbsp;&nbsp;lang:und | 5067 | 173 | 174 | 0.967 | 0.967 | 0.967 |
| acts | 303 | 175 | 8 | 0.634 | 0.974 | 0.768 |
| contexts | 284 | 910 | 1328 | 0.238 | 0.176 | 0.202 |
| main subject | 440 | 524 | 13 | 0.456 | 0.971 | 0.621 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 222

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 32592 | 33634 | 0.969 |
| &nbsp;&nbsp;kind:ABBREVIATED | 12525 | 13514 | 0.927 |
| &nbsp;&nbsp;kind:BINOMIAL | 12229 | 12246 | 0.999 |
| &nbsp;&nbsp;kind:TRINOMIAL | 457 | 462 | 0.989 |
| &nbsp;&nbsp;kind:UNINOMIAL | 7381 | 7412 | 0.996 |

## False positives (30 of 1786 recorded)

- `pensoft:zookeys.1196.117947` [BINOMIAL] Agarwal I (2024) Two new species of the «Cnemaspis galaxia» complex (Squamata, Gekkonidae) from the
- `pensoft:mycokeys.110.134132` [BINOMIAL] -C (2024) Interesting mycoparasites and «Paradingleyomyces lepidopterorum» gen. et sp. nov. (Hypocreales, Polyceph
- `pensoft:bdj.14.e186195` [UNINOMIAL] The authors are grateful to «Ilaria» Rosati and Martina Pulieri for their su
- `pensoft:zookeys.1279.188050` [BINOMIAL]  AV, Le MD, Ziegler T, Nguyen TQ (2026) «Sphenomorphus puhoatensis» (Squamata, Scincidae), a new skink from
- `pensoft:phytokeys.279.207098` [UNINOMIAL] ve recovered the genus as sister to the «Apocopis»–Germainia–Pogonatherum clade, supportin
- `pensoft:bdj.12.e134521` [UNINOMIAL] hnochiton species. A I. boninensis from «Jeju», dorsal view; B I. boninensis from Jeju
- `pensoft:mycokeys.124.172775` [UNINOMIAL] ang W-Y, Wang X-C (2025) New species of «Aspergillus» in sections Cavernicolarum and Nigri fr
- `pensoft:zookeys.1244.146861` [UNINOMIAL]  Oboňa J (2025) Scuttle flies (Diptera, «Phoridae») collected by mosquito trap from Košice
- `pensoft:mycokeys.125.168474` [UNINOMIAL]  combined multi-locus (SSU-ITS-LSU-RPB1-«Act») phylogenetic analyses with detailed mo
- `pensoft:zookeys.1236.145914` [UNINOMIAL] al phylogenomics of pygmy grasshoppers («Orthoptera», Tetrigidae, Metrodorinae): description
- `pensoft:zookeys.1225.125030` [UNINOMIAL] aviour of terrestrial isopods (Isopoda, «Oniscidea»): a field experiment. In: Tuf IH, Tajov
- `pensoft:zookeys.1268.173464` [UNINOMIAL] freshwater mussel subtribe Cristariina («Bivalvia», Unionidae) in China: description of a 
- `pensoft:zookeys.1214.132950` [BINOMIAL] z J (2024) Complementary description of «Peltidium nayarit» (Copepoda, Harpaticoida, Peltidiidae) a
- `pensoft:mycokeys.123.160960` [UNINOMIAL] ification of new species and records of «Daldinia» (Hypoxylaceae, Xylariales) from Guizhou
- `pensoft:phytokeys.251.135126` [BINOMIAL] , He S-T, Wen F, Bai X-X, Li M-J (2025) «Primulina xingyiensis» (Gesneriaceae), a new species in the ka
- `pensoft:mycokeys.133.187172` [UNINOMIAL] c species traditionally assigned to the «Viride» clade. Phylogenetic analyses recovered 
- `pensoft:mycokeys.107.122026` [UNINOMIAL] morphology and multigene phylogeny from «Hainan» and Yunnan, China
- `pensoft:zookeys.1275.178507` [BINOMIAL]  Nepal revealed by a new species of the «Cyrtodactylus (Geckoella) nebulosus» complex (Reptilia, Squamata) from Nepal
- `pensoft:phytokeys.251.137015` [BINOMIAL] Y, Wang B-M, Huang Y-S, Tong Y-H (2025) «Agapetes hongheensis» (Ericaceae), a new species from Yunnan,
- `pensoft:zookeys.1265.168108` [BINOMIAL]  B, Abdalla A, Masri M, Elfaki E (2025) «Paragomphus alami» sp. nov. (Odonata, Gomphidae): a new dr
- `pensoft:phytokeys.257.153202` [BINOMIAL] g H-C (2025) Taxonomic clarification of «Silene dawoensis» (Caryophyllaceae): synonymization with 
- `pensoft:zookeys.1232.142699` [BINOMIAL] nclature follows Gerecke et al. (2016). «The holotype» of the new species is deposited in Natu
- `pensoft:zookeys.1258.168452` [BINOMIAL] ) Morphology and molecular phylogeny of «Monomicrocaryon trimarginalis» sp. nov. (Ciliophora, Hypotricha), a ne
- `pensoft:mycokeys.128.178090` [UNINOMIAL] across various locations in Sichuan and «Yunnan» Provinces. Morphological characteristic
- `pensoft:phytokeys.270.174879` [BINOMIAL] n Y, Yang H, Liu C, Song X, Ma S (2026) «Impatiens longcanggouensis» (Balsaminaceae): a new species from Sic
- `pensoft:mycokeys.134.187344` [UNINOMIAL] M, Janik P, Zubek S (2026) A new genus («Durabilispora») and two new species (D. carpatica, Dom
- `pensoft:zookeys.1210.125611` [BINOMIAL] on map are also provided for species of «Amemboa occurring» in China.
- `pensoft:phytokeys.280.206680` [BINOMIAL] Yan X, Wang S-W, Wei N, Wang Q-F (2026) «Eureiandra orientalis» (Cucurbitaceae), a new species from Ken
- `pensoft:bdj.12.e119481` [UNINOMIAL]  location is just a short walk from the «Kuala» Belalong Field Studies Centre (KBFSC). 
- `pensoft:zookeys.1216.128080` [UNINOMIAL]  Cong P (2024) A new epigean species of «Trichopeltis» Pocock, 1894 from southwest China (Dipl

## False negatives (30 of 1984 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] rysian families of uncertain placement («Heliocosmidae» and Millieriidae), while three glossata
- `pensoft:bdj.14.e161845` [BINOMIAL] «Nutallochiton martiali»
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ia. Both new species are members of the «ornata» subclade within the beddomei clade. The
- `pensoft:mycokeys.110.134132` [UNINOMIAL] sed in an apical or subapical pulvinate «cushion», filiform asci and disarticulating asco
- `pensoft:bdj.14.e186195` [UNINOMIAL] he keywords “amphipod*”, “peracarid*”, “«crustacea»*”, “checklist" in combination with the 
- `pensoft:phytokeys.279.207098` [UNINOMIAL] cies delimitation in Imperata (Poaceae, «Andropogoneae») is complicated by overlapping morpholo
- `pensoft:bdj.12.e134521` [UNINOMIAL] «Chiton» species belonging to the genus Ischnoch
- `pensoft:mycokeys.124.172775` [UNINOMIAL] site is the second member of the series «Hainanici» in section Cavernicolarum of subgenus N
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Scuttle flies («Diptera», Phoridae) collected by mosquito trap f
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Mortierellaceae belongs to «Mortierellomycota», Mortierellomycotina, Mortierellomycete
- `pensoft:zookeys.1236.145914` [UNINOMIAL] «Teredorus» hainanensis = Systolederus hainanensis 
- `pensoft:zookeys.1225.125030` [UNINOMIAL] lity of both species was similar (meanP.«scaber» = 0.54 m, meanA.versicolor = 0.57 m; pE
- `pensoft:zookeys.1268.173464` [UNINOMIAL] a. Currently, there are four species of «Cristaria» recorded in China: C. truncata Dang, 19
- `pensoft:zookeys.1214.132950` [UNINOMIAL] ription of Peltidium nayarit (Copepoda, «Harpaticoida», Peltidiidae) and a new record at Revil
- `pensoft:mycokeys.123.160960` [UNINOMIAL] The stromata of «Daldinia» fungi are prominent and persistent, oft
- `pensoft:mycokeys.133.187172` [UNINOMIAL] f five novel Trichoderma (Hypocreaceae, «Hypocreales») species isolated from decaying wood in
- `pensoft:mycokeys.107.122026` [UNINOMIAL] «Pestalotiopsis» fungi are widely distributed all over t
- `pensoft:zookeys.1275.178507` [ABBREVIATED] Cyrtodactylus (Geckoella): blue circles «C. albofasciatus»-C. deccanensis complex; yellow circles 
- `pensoft:phytokeys.251.137015` [UNINOMIAL] her (Airy Shaw 1935, 1959). In the ser. «Longifiles», except our new species, only two other
- `pensoft:zookeys.1265.168108` [UNINOMIAL] raits with P. elpidius Ris, 1921 as the «elpidius»-group. This informal grouping does not 
- `pensoft:phytokeys.257.153202` [UNINOMIAL]  recognized and 67 species are endemic. «Silene» taxa can be found throughout the countr
- `pensoft:zookeys.1232.142699` [UNINOMIAL] ith the description of one new species («Acari», Hydrachnidia)
- `pensoft:zookeys.1258.168452` [UNINOMIAL] Monomicrocaryon trimarginalis sp. nov. («Ciliophora», Hypotricha), a new soil ciliate specie
- `pensoft:mycokeys.128.178090` [UNINOMIAL] ted the family as incertae sedis within «Xylariomycetidae», whereas later studies (Hyde et al. 202
- `pensoft:phytokeys.270.174879` [UNINOMIAL] ult to separate and reconstruct, making «Impatiens» one of the most taxonomically challengi
- `pensoft:mycokeys.134.187344` [UNINOMIAL] ungi (AMF), that produce glomoid spores «sensu» Morton and Redecker (2001). This order 
- `pensoft:zookeys.1210.125611` [UNINOMIAL] on map are also provided for species of «Amemboa» occurring in China.
- `pensoft:bdj.12.e119481` [UNINOMIAL] enus: Clavicornaltica; specificEpithet: «mataikanensis»; taxonRank: species; scientificNameAuth
- `pensoft:zookeys.1216.128080` [UNINOMIAL] , 1894 from southwest China (Diplopoda, «Polydesmida», Cryptodesmidae)
- `pensoft:zookeys.1240.151021` [UNINOMIAL] wo new species of Nitocrella (Copepoda, «Harpacticoida») from a spring in Loei Province, northe
