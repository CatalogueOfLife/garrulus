# pipeline-evidence-p5 on pensoft / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 200

Finder: pipeline 0.1.0-SNAPSHOT, config `2d645abfa2d3c48f48dc2ca7288dc33eeae7175fb9e65c9da80119708ed14987`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 3456 recorded false positives, 500 of 1638 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 578 (BOLD_BIN 578)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 37557 | 3456 | 1638 | 0.916 | 0.958 | 0.936 |
| &nbsp;&nbsp;block:ABSTRACT | 1515 | 84 | 45 | 0.947 | 0.971 | 0.959 |
| &nbsp;&nbsp;block:CAPTION | 3109 | 180 | 119 | 0.945 | 0.963 | 0.954 |
| &nbsp;&nbsp;block:FOOTNOTE | 17 | 5 | 0 | 0.773 | 1.000 | 0.872 |
| &nbsp;&nbsp;block:HEADING | 1029 | 72 | 26 | 0.935 | 0.975 | 0.955 |
| &nbsp;&nbsp;block:PARAGRAPH | 21021 | 2579 | 1013 | 0.891 | 0.954 | 0.921 |
| &nbsp;&nbsp;block:TABLE_CELL | 10324 | 508 | 414 | 0.953 | 0.961 | 0.957 |
| &nbsp;&nbsp;block:TITLE | 542 | 28 | 21 | 0.951 | 0.963 | 0.957 |
| &nbsp;&nbsp;kind:ABBREVIATED | 13592 | 75 | 449 | 0.995 | 0.968 | 0.981 |
| &nbsp;&nbsp;kind:BINOMIAL | 12345 | 308 | 99 | 0.976 | 0.992 | 0.984 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 84 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 468 | 7 | 74 | 0.985 | 0.863 | 0.920 |
| &nbsp;&nbsp;kind:UNINOMIAL | 11152 | 2982 | 1016 | 0.789 | 0.917 | 0.848 |
| &nbsp;&nbsp;lang:en | 32448 | 3119 | 1506 | 0.912 | 0.956 | 0.933 |
| &nbsp;&nbsp;lang:und | 5109 | 337 | 132 | 0.938 | 0.975 | 0.956 |
| acts | 303 | 176 | 8 | 0.633 | 0.974 | 0.767 |
| contexts | 284 | 913 | 1328 | 0.237 | 0.176 | 0.202 |
| main subject | 440 | 545 | 13 | 0.447 | 0.971 | 0.612 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 222

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 32791 | 33891 | 0.968 |
| &nbsp;&nbsp;kind:ABBREVIATED | 12589 | 13592 | 0.926 |
| &nbsp;&nbsp;kind:BINOMIAL | 12256 | 12273 | 0.999 |
| &nbsp;&nbsp;kind:TRINOMIAL | 457 | 462 | 0.989 |
| &nbsp;&nbsp;kind:UNINOMIAL | 7489 | 7564 | 0.990 |

## False positives (30 of 3456 recorded)

- `pensoft:zookeys.1291.204651` [BINOMIAL] n superfamilies. Maximum likelihood and «Bayesian inference» methods were used to reconstruct phylog
- `pensoft:bdj.12.e118010` [UNINOMIAL] entified, one of which occurs along the «Cordillera» Oretana and the other includes all othe
- `pensoft:zookeys.1196.117947` [BINOMIAL] Agarwal I (2024) Two new species of the «Cnemaspis galaxia» complex (Squamata, Gekkonidae) from the
- `pensoft:mycokeys.110.134132` [BINOMIAL] cteristics. Maximum likelihood (ML) and «Bayesian inference» analyses (BI) of ITS, SSU, LSU, tef-1α,
- `pensoft:bdj.14.e186195` [UNINOMIAL] The authors are grateful to «Ilaria» Rosati and Martina Pulieri for their su
- `pensoft:zookeys.1279.188050` [BINOMIAL]  AV, Le MD, Ziegler T, Nguyen TQ (2026) «Sphenomorphus puhoatensis» (Squamata, Scincidae), a new skink from
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Corresponding author: «Juliana» Marzinek (jmarzinek@ufu.br)
- `pensoft:bdj.12.e134521` [UNINOMIAL] hnochiton species. A I. boninensis from «Jeju», dorsal view; B I. boninensis from Jeju
- `pensoft:mycokeys.124.172775` [UNINOMIAL] ang W-Y, Wang X-C (2025) New species of «Aspergillus» in sections Cavernicolarum and Nigri fr
- `pensoft:zookeys.1244.146861` [UNINOMIAL]  Oboňa J (2025) Scuttle flies (Diptera, «Phoridae») collected by mosquito trap from Košice
- `pensoft:mycokeys.125.168474` [UNINOMIAL] «Unveiling» species diversity within Mortierellomyc
- `pensoft:zookeys.1236.145914` [UNINOMIAL] al phylogenomics of pygmy grasshoppers («Orthoptera», Tetrigidae, Metrodorinae): description
- `pensoft:zookeys.1225.125030` [UNINOMIAL] ering behaviour of terrestrial isopods («Isopoda», Oniscidea): a field experiment. In: Tu
- `pensoft:zookeys.1268.173464` [UNINOMIAL] ision of the freshwater mussel subtribe «Cristariina» (Bivalvia, Unionidae) in China: descrip
- `pensoft:zookeys.1214.132950` [BINOMIAL] z J (2024) Complementary description of «Peltidium nayarit» (Copepoda, Harpaticoida, Peltidiidae) a
- `pensoft:mycokeys.123.160960` [UNINOMIAL] ification of new species and records of «Daldinia» (Hypoxylaceae, Xylariales) from Guizhou
- `pensoft:phytokeys.251.135126` [BINOMIAL] , He S-T, Wen F, Bai X-X, Li M-J (2025) «Primulina xingyiensis» (Gesneriaceae), a new species in the ka
- `pensoft:mycokeys.133.187172` [UNINOMIAL] c species traditionally assigned to the «Viride» clade. Phylogenetic analyses recovered 
- `pensoft:mycokeys.107.122026` [UNINOMIAL] morphology and multigene phylogeny from «Hainan» and Yunnan, China
- `pensoft:zookeys.1275.178507` [BINOMIAL]  Nepal revealed by a new species of the «Cyrtodactylus (Geckoella) nebulosus» complex (Reptilia, Squamata) from Nepal
- `pensoft:phytokeys.251.137015` [UNINOMIAL] heensis (Ericaceae), a new species from «Yunnan», China
- `pensoft:zookeys.1265.168108` [BINOMIAL]  B, Abdalla A, Masri M, Elfaki E (2025) «Paragomphus alami» sp. nov. (Odonata, Gomphidae): a new dr
- `pensoft:phytokeys.257.153202` [BINOMIAL] g H-C (2025) Taxonomic clarification of «Silene dawoensis» (Caryophyllaceae): synonymization with 
- `pensoft:zookeys.1232.142699` [BINOMIAL] nclature follows Gerecke et al. (2016). «The holotype» of the new species is deposited in Natu
- `pensoft:zookeys.1258.168452` [ABBREVIATED] ov. is placed within a clade containing «M. euglenivorum» euglenivorum and species belonging to Q
- `pensoft:mycokeys.128.178090` [UNINOMIAL] rsity-rich regions, such as Sichuan and «Yunnan» Provinces in China, have notably increa
- `pensoft:phytokeys.270.174879` [BINOMIAL] n Y, Yang H, Liu C, Song X, Ma S (2026) «Impatiens longcanggouensis» (Balsaminaceae): a new species from Sic
- `pensoft:mycokeys.134.187344` [UNINOMIAL] M, Janik P, Zubek S (2026) A new genus («Durabilispora») and two new species (D. carpatica, Dom
- `pensoft:zookeys.1210.125611` [BINOMIAL] on map are also provided for species of «Amemboa occurring» in China.
- `pensoft:phytokeys.280.206680` [UNINOMIAL] bitaceae), a new species from Kenya and «Tanzania»

## False negatives (30 of 1638 recorded)

- `pensoft:bdj.14.e161845` [BINOMIAL] «Nutallochiton martiali»
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ia. Both new species are members of the «ornata» subclade within the beddomei clade. The
- `pensoft:mycokeys.110.134132` [UNINOMIAL] sed in an apical or subapical pulvinate «cushion», filiform asci and disarticulating asco
- `pensoft:bdj.14.e186195` [UNINOMIAL] ave been consolidated through the World «Amphipoda» Database (WAD), part of the World Regis
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Imperata Cirillo (Poaceae, «Andropogoneae») is a cosmopolitan grass genus with app
- `pensoft:bdj.12.e134521` [UNINOMIAL] «Chiton» species belonging to the genus Ischnoch
- `pensoft:mycokeys.124.172775` [UNINOMIAL] site is the second member of the series «Hainanici» in section Cavernicolarum of subgenus N
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Phorid flies («Diptera»: Phoridae) belong to the suborder Cyclo
- `pensoft:mycokeys.125.168474` [UNINOMIAL] , followed by Linnemannia with 24, then «Podia» and Entomortierella in equal third plac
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
- `pensoft:zookeys.1258.168452` [UNINOMIAL] yon trimarginalis sp. nov. (Ciliophora, «Hypotricha»), a new soil ciliate species from South
- `pensoft:phytokeys.270.174879` [UNINOMIAL] ult to separate and reconstruct, making «Impatiens» one of the most taxonomically challengi
- `pensoft:mycokeys.134.187344` [UNINOMIAL] ungi (AMF), that produce glomoid spores «sensu» Morton and Redecker (2001). This order 
- `pensoft:zookeys.1210.125611` [UNINOMIAL] on map are also provided for species of «Amemboa» occurring in China.
- `pensoft:bdj.12.e119481` [UNINOMIAL] enus: Clavicornaltica; specificEpithet: «mataikanensis»; taxonRank: species; scientificNameAuth
- `pensoft:zookeys.1216.128080` [UNINOMIAL] , 1894 from southwest China (Diplopoda, «Polydesmida», Cryptodesmidae)
- `pensoft:zookeys.1240.151021` [UNINOMIAL] wo new species of Nitocrella (Copepoda, «Harpacticoida») from a spring in Loei Province, northe
- `pensoft:phytokeys.263.163711` [UNINOMIAL] The specific epithet «wulingense» refers to the Wuling Mountains (武陵山), w
- `pensoft:phytokeys.276.181524` [BINOMIAL] «Ornithoboea maxwellii» var. minutiflora
