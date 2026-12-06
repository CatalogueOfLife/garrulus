# pipeline-evidence-p15 on pensoft / test (mode A, match STRICT)

Date: 2026-12-06

Documents: 200

Finder: pipeline 0.1.0-SNAPSHOT, config `6d4d4dc83b7fd187df37fcf3d21693aabafd95ec5db7505eb45b70a30fcfde01`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1701 recorded false positives, 500 of 1655 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 578 (BOLD_BIN 578)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 37540 | 1701 | 1655 | 0.957 | 0.958 | 0.957 |
| &nbsp;&nbsp;block:ABSTRACT | 1516 | 51 | 44 | 0.967 | 0.972 | 0.970 |
| &nbsp;&nbsp;block:CAPTION | 3109 | 116 | 119 | 0.964 | 0.963 | 0.964 |
| &nbsp;&nbsp;block:FOOTNOTE | 17 | 2 | 0 | 0.895 | 1.000 | 0.944 |
| &nbsp;&nbsp;block:HEADING | 1019 | 37 | 36 | 0.965 | 0.966 | 0.965 |
| &nbsp;&nbsp;block:PARAGRAPH | 21063 | 1371 | 971 | 0.939 | 0.956 | 0.947 |
| &nbsp;&nbsp;block:TABLE_CELL | 10272 | 110 | 466 | 0.989 | 0.957 | 0.973 |
| &nbsp;&nbsp;block:TITLE | 544 | 14 | 19 | 0.975 | 0.966 | 0.971 |
| &nbsp;&nbsp;kind:ABBREVIATED | 13591 | 67 | 450 | 0.995 | 0.968 | 0.981 |
| &nbsp;&nbsp;kind:BINOMIAL | 12376 | 237 | 68 | 0.981 | 0.995 | 0.988 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 22 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 485 | 8 | 57 | 0.984 | 0.895 | 0.937 |
| &nbsp;&nbsp;kind:UNINOMIAL | 11088 | 1367 | 1080 | 0.890 | 0.911 | 0.901 |
| &nbsp;&nbsp;lang:en | 32459 | 1584 | 1495 | 0.953 | 0.956 | 0.955 |
| &nbsp;&nbsp;lang:und | 5081 | 117 | 160 | 0.977 | 0.969 | 0.973 |
| acts | 303 | 175 | 8 | 0.634 | 0.974 | 0.768 |
| contexts | 284 | 899 | 1328 | 0.240 | 0.176 | 0.203 |
| main subject | 441 | 530 | 12 | 0.454 | 0.974 | 0.619 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 224

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 32904 | 33995 | 0.968 |
| &nbsp;&nbsp;kind:ABBREVIATED | 12595 | 13591 | 0.927 |
| &nbsp;&nbsp;kind:BINOMIAL | 12287 | 12304 | 0.999 |
| &nbsp;&nbsp;kind:TRINOMIAL | 475 | 479 | 0.992 |
| &nbsp;&nbsp;kind:UNINOMIAL | 7547 | 7621 | 0.990 |

## False positives (30 of 1701 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] yceraldehyde-3-phosphate dehydrogenase («GAPDH»), isocitrate dehydrogenase (IDH), cytos
- `pensoft:bdj.14.e161845` [UNINOMIAL] g authors: Jeremías Benjamín Norambuena «Molina» (jenorambuena@udec.cl), Laura Tavera Ma
- `pensoft:bdj.14.e191590` [UNINOMIAL] We are grateful to «Familia» Nikola Ltd. (Sofia), a Bulgarian muesli
- `pensoft:zookeys.1196.117947` [BINOMIAL] Agarwal I (2024) Two new species of the «Cnemaspis galaxia» complex (Squamata, Gekkonidae) from the
- `pensoft:mycokeys.110.134132` [UNINOMIAL] Interesting mycoparasites and «Paradingleyomyces» lepidopterorum gen. et sp. nov. (Hypocr
- `pensoft:bdj.14.e186195` [UNINOMIAL] «Antonina» Badalucco, Sabrina Lo Brutto, Jean-Clau
- `pensoft:zookeys.1279.188050` [BINOMIAL]  AV, Le MD, Ziegler T, Nguyen TQ (2026) «Sphenomorphus puhoatensis» (Squamata, Scincidae), a new skink from
- `pensoft:phytokeys.279.207098` [UNINOMIAL] ve recovered the genus as sister to the «Apocopis»–Germainia–Pogonatherum clade, supportin
- `pensoft:bdj.12.e134521` [UNINOMIAL] hnochiton species. A I. boninensis from «Jeju», dorsal view; B I. boninensis from Jeju
- `pensoft:mycokeys.124.172775` [UNINOMIAL] ang W-Y, Wang X-C (2025) New species of «Aspergillus» in sections Cavernicolarum and Nigri fr
- `pensoft:zookeys.1244.146861` [UNINOMIAL]  Oboňa J (2025) Scuttle flies (Diptera, «Phoridae») collected by mosquito trap from Košice
- `pensoft:mycokeys.125.168474` [UNINOMIAL]  combined multi-locus (SSU-ITS-LSU-RPB1-«Act») phylogenetic analyses with detailed mo
- `pensoft:zookeys.1236.145914` [UNINOMIAL] al phylogenomics of pygmy grasshoppers («Orthoptera», Tetrigidae, Metrodorinae): description
- `pensoft:zookeys.1225.125030` [UNINOMIAL] ering behaviour of terrestrial isopods («Isopoda», Oniscidea): a field experiment. In: Tu
- `pensoft:zookeys.1268.173464` [UNINOMIAL] freshwater mussel subtribe Cristariina («Bivalvia», Unionidae) in China: description of a 
- `pensoft:zookeys.1214.132950` [BINOMIAL] z J (2024) Complementary description of «Peltidium nayarit» (Copepoda, Harpaticoida, Peltidiidae) a
- `pensoft:mycokeys.123.160960` [UNINOMIAL] ification of new species and records of «Daldinia» (Hypoxylaceae, Xylariales) from Guizhou
- `pensoft:phytokeys.251.135126` [BINOMIAL] , He S-T, Wen F, Bai X-X, Li M-J (2025) «Primulina xingyiensis» (Gesneriaceae), a new species in the ka
- `pensoft:mycokeys.133.187172` [UNINOMIAL] c species traditionally assigned to the «Viride» clade. Phylogenetic analyses recovered 
- `pensoft:mycokeys.107.122026` [UNINOMIAL]  L, Zhang X (2024) Three new species of «Pestalotiopsis» (Amphisphaeriales, Sporocadaceae) were 
- `pensoft:zookeys.1275.178507` [BINOMIAL]  Nepal revealed by a new species of the «Cyrtodactylus (Geckoella) nebulosus» complex (Reptilia, Squamata) from Nepal
- `pensoft:phytokeys.251.137015` [BINOMIAL] Y, Wang B-M, Huang Y-S, Tong Y-H (2025) «Agapetes hongheensis» (Ericaceae), a new species from Yunnan,
- `pensoft:zookeys.1265.168108` [BINOMIAL]  B, Abdalla A, Masri M, Elfaki E (2025) «Paragomphus alami» sp. nov. (Odonata, Gomphidae): a new dr
- `pensoft:phytokeys.257.153202` [BINOMIAL] g H-C (2025) Taxonomic clarification of «Silene dawoensis» (Caryophyllaceae): synonymization with 
- `pensoft:zookeys.1232.142699` [BINOMIAL] nclature follows Gerecke et al. (2016). «The holotype» of the new species is deposited in Natu
- `pensoft:zookeys.1258.168452` [BINOMIAL] ) Morphology and molecular phylogeny of «Monomicrocaryon trimarginalis» sp. nov. (Ciliophora, Hypotricha), a ne
- `pensoft:mycokeys.128.178090` [UNINOMIAL] ovelties and phylogenetic insights into «Cainiaceae» (Xylariales, Sordariomycetes) associate
- `pensoft:phytokeys.270.174879` [BINOMIAL] n Y, Yang H, Liu C, Song X, Ma S (2026) «Impatiens longcanggouensis» (Balsaminaceae): a new species from Sic
- `pensoft:mycokeys.134.187344` [UNINOMIAL] M, Janik P, Zubek S (2026) A new genus («Durabilispora») and two new species (D. carpatica, Dom
- `pensoft:zookeys.1210.125611` [UNINOMIAL]  Jin Z, Ye Z (2024) Taxonomic review of «Amemboa» Esaki, 1925 from China, with descriptio

## False negatives (30 of 1655 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] rysian families of uncertain placement («Heliocosmidae» and Millieriidae), while three glossata
- `pensoft:bdj.14.e161845` [UNINOMIAL] General information of the «Polyplacophora» Collection
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ia. Both new species are members of the «ornata» subclade within the beddomei clade. The
- `pensoft:mycokeys.110.134132` [UNINOMIAL] sed in an apical or subapical pulvinate «cushion», filiform asci and disarticulating asco
- `pensoft:bdj.14.e186195` [UNINOMIAL] ave been consolidated through the World «Amphipoda» Database (WAD), part of the World Regis
- `pensoft:phytokeys.279.207098` [UNINOMIAL] as traditionally placed in the subtribe «Saccharinae» (Clayton and Renvoize 1986), phylogenet
- `pensoft:bdj.12.e134521` [UNINOMIAL] «Chiton» species belonging to the genus Ischnoch
- `pensoft:mycokeys.124.172775` [UNINOMIAL] site is the second member of the series «Hainanici» in section Cavernicolarum of subgenus N
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Phorid flies («Diptera»: Phoridae) belong to the suborder Cyclo
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Mortierellaceae belongs to «Mortierellomycota», Mortierellomycotina, Mortierellomycete
- `pensoft:zookeys.1236.145914` [UNINOMIAL] «Teredorus» hainanensis = Systolederus hainanensis 
- `pensoft:zookeys.1225.125030` [UNINOMIAL] lity of both species was similar (meanP.«scaber» = 0.54 m, meanA.versicolor = 0.57 m; pE
- `pensoft:zookeys.1268.173464` [UNINOMIAL] a. Currently, there are four species of «Cristaria» recorded in China: C. truncata Dang, 19
- `pensoft:zookeys.1214.132950` [UNINOMIAL] ription of Peltidium nayarit (Copepoda, «Harpaticoida», Peltidiidae) and a new record at Revil
- `pensoft:mycokeys.123.160960` [UNINOMIAL] The stromata of «Daldinia» fungi are prominent and persistent, oft
- `pensoft:mycokeys.133.187172` [UNINOMIAL]  genus Trichoderma Pers. (Hypocreaceae, «Hypocreales», Sordariomycetes, Ascomycota) is a wide
- `pensoft:mycokeys.107.122026` [UNINOMIAL] «Pestalotiopsis» fungi are widely distributed all over t
- `pensoft:zookeys.1275.178507` [UNINOMIAL] m thawed liver tissues of both Nepalese «Cyrtodactylus» samples using the Qiagen DNeasy kit and
- `pensoft:phytokeys.251.137015` [UNINOMIAL] her (Airy Shaw 1935, 1959). In the ser. «Longifiles», except our new species, only two other
- `pensoft:zookeys.1265.168108` [UNINOMIAL] raits with P. elpidius Ris, 1921 as the «elpidius»-group. This informal grouping does not 
- `pensoft:phytokeys.257.153202` [UNINOMIAL]  recognized and 67 species are endemic. «Silene» taxa can be found throughout the countr
- `pensoft:zookeys.1232.142699` [UNINOMIAL] ith the description of one new species («Acari», Hydrachnidia)
- `pensoft:zookeys.1258.168452` [UNINOMIAL] yon trimarginalis sp. nov. (Ciliophora, «Hypotricha»), a new soil ciliate species from South
- `pensoft:mycokeys.128.178090` [UNINOMIAL] ted the family as incertae sedis within «Xylariomycetidae», whereas later studies (Hyde et al. 202
- `pensoft:phytokeys.270.174879` [UNINOMIAL] ult to separate and reconstruct, making «Impatiens» one of the most taxonomically challengi
- `pensoft:mycokeys.134.187344` [UNINOMIAL] ungi (AMF), that produce glomoid spores «sensu» Morton and Redecker (2001). This order 
- `pensoft:zookeys.1210.125611` [UNINOMIAL] on map are also provided for species of «Amemboa» occurring in China.
- `pensoft:bdj.12.e119481` [UNINOMIAL] enus: Clavicornaltica; specificEpithet: «mataikanensis»; taxonRank: species; scientificNameAuth
- `pensoft:zookeys.1216.128080` [UNINOMIAL] , 1894 from southwest China (Diplopoda, «Polydesmida», Cryptodesmidae)
- `pensoft:zookeys.1240.151021` [UNINOMIAL] wo new species of Nitocrella (Copepoda, «Harpacticoida») from a spring in Loei Province, northe
