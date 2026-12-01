# pipeline-evidence-p4 on pensoft / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 200

Finder: pipeline 0.1.0-SNAPSHOT, config `d607f1130d21d159e9b4cc16cc5e39aa26d237f069cea9d3bc8d268d00a0f657`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1725 recorded false positives, 500 of 2195 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 578 (BOLD_BIN 578)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 37000 | 1725 | 2195 | 0.955 | 0.944 | 0.950 |
| &nbsp;&nbsp;block:ABSTRACT | 1493 | 37 | 67 | 0.976 | 0.957 | 0.966 |
| &nbsp;&nbsp;block:CAPTION | 3078 | 75 | 150 | 0.976 | 0.954 | 0.965 |
| &nbsp;&nbsp;block:FOOTNOTE | 17 | 2 | 0 | 0.895 | 1.000 | 0.944 |
| &nbsp;&nbsp;block:HEADING | 1025 | 38 | 30 | 0.964 | 0.972 | 0.968 |
| &nbsp;&nbsp;block:PARAGRAPH | 20677 | 1300 | 1357 | 0.941 | 0.938 | 0.940 |
| &nbsp;&nbsp;block:TABLE_CELL | 10181 | 256 | 557 | 0.975 | 0.948 | 0.962 |
| &nbsp;&nbsp;block:TITLE | 529 | 17 | 34 | 0.969 | 0.940 | 0.954 |
| &nbsp;&nbsp;kind:ABBREVIATED | 13499 | 71 | 542 | 0.995 | 0.961 | 0.978 |
| &nbsp;&nbsp;kind:BINOMIAL | 12242 | 198 | 202 | 0.984 | 0.984 | 0.984 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 29 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 459 | 6 | 83 | 0.987 | 0.847 | 0.912 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10800 | 1421 | 1368 | 0.884 | 0.888 | 0.886 |
| &nbsp;&nbsp;lang:en | 31943 | 1595 | 2011 | 0.952 | 0.941 | 0.947 |
| &nbsp;&nbsp;lang:und | 5057 | 130 | 184 | 0.975 | 0.965 | 0.970 |
| acts | 303 | 175 | 8 | 0.634 | 0.974 | 0.768 |
| contexts | 284 | 909 | 1328 | 0.238 | 0.176 | 0.202 |
| main subject | 440 | 520 | 13 | 0.458 | 0.971 | 0.623 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 224

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 32441 | 33478 | 0.969 |
| &nbsp;&nbsp;kind:ABBREVIATED | 12511 | 13499 | 0.927 |
| &nbsp;&nbsp;kind:BINOMIAL | 12153 | 12170 | 0.999 |
| &nbsp;&nbsp;kind:TRINOMIAL | 449 | 453 | 0.991 |
| &nbsp;&nbsp;kind:UNINOMIAL | 7328 | 7356 | 0.996 |

## False positives (30 of 1725 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] nase (GAPDH), isocitrate dehydrogenase («IDH»), cytosolic malate dehydrogenase (MDH),
- `pensoft:zookeys.1196.117947` [BINOMIAL] Agarwal I (2024) Two new species of the «Cnemaspis galaxia» complex (Squamata, Gekkonidae) from the
- `pensoft:mycokeys.110.134132` [BINOMIAL] -C (2024) Interesting mycoparasites and «Paradingleyomyces lepidopterorum» gen. et sp. nov. (Hypocreales, Polyceph
- `pensoft:zookeys.1279.188050` [BINOMIAL]  AV, Le MD, Ziegler T, Nguyen TQ (2026) «Sphenomorphus puhoatensis» (Squamata, Scincidae), a new skink from
- `pensoft:phytokeys.279.207098` [UNINOMIAL] ve recovered the genus as sister to the «Apocopis»–Germainia–Pogonatherum clade, supportin
- `pensoft:mycokeys.124.172775` [UNINOMIAL] ang W-Y, Wang X-C (2025) New species of «Aspergillus» in sections Cavernicolarum and Nigri fr
- `pensoft:zookeys.1244.146861` [UNINOMIAL]  Oboňa J (2025) Scuttle flies (Diptera, «Phoridae») collected by mosquito trap from Košice
- `pensoft:mycokeys.125.168474` [UNINOMIAL]  that combined multi-locus (SSU-ITS-LSU-«RPB»1-Act) phylogenetic analyses with detail
- `pensoft:zookeys.1236.145914` [UNINOMIAL] al phylogenomics of pygmy grasshoppers («Orthoptera», Tetrigidae, Metrodorinae): description
- `pensoft:zookeys.1225.125030` [UNINOMIAL] aviour of terrestrial isopods (Isopoda, «Oniscidea»): a field experiment. In: Tuf IH, Tajov
- `pensoft:zookeys.1268.173464` [UNINOMIAL] freshwater mussel subtribe Cristariina («Bivalvia», Unionidae) in China: description of a 
- `pensoft:zookeys.1214.132950` [BINOMIAL] z J (2024) Complementary description of «Peltidium nayarit» (Copepoda, Harpaticoida, Peltidiidae) a
- `pensoft:mycokeys.123.160960` [UNINOMIAL] ification of new species and records of «Daldinia» (Hypoxylaceae, Xylariales) from Guizhou
- `pensoft:phytokeys.251.135126` [BINOMIAL] , He S-T, Wen F, Bai X-X, Li M-J (2025) «Primulina xingyiensis» (Gesneriaceae), a new species in the ka
- `pensoft:mycokeys.133.187172` [UNINOMIAL] gibrachiatum, Harzianum, Psychrophilum, «Semiorbis», and Brevicompactum clades. The discove
- `pensoft:mycokeys.107.122026` [UNINOMIAL] morphology and multigene phylogeny from «Hainan» and Yunnan, China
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
- `pensoft:phytokeys.280.206680` [BINOMIAL] Yan X, Wang S-W, Wei N, Wang Q-F (2026) «Eureiandra orientalis» (Cucurbitaceae), a new species from Ken
- `pensoft:zookeys.1216.128080` [UNINOMIAL]  Cong P (2024) A new epigean species of «Trichopeltis» Pocock, 1894 from southwest China (Dipl
- `pensoft:zookeys.1240.151021` [UNINOMIAL]  Sanoamuang L (2025) Two new species of «Nitocrella» (Copepoda, Harpacticoida) from a spring
- `pensoft:phytokeys.263.163711` [BINOMIAL] Yue X, Pan X, Liu Y, Ye J (2025) «Pternopetalum wulingense» (Apiaceae), a new species from the Wuli

## False negatives (30 of 2195 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] rysian families of uncertain placement («Heliocosmidae» and Millieriidae), while three glossata
- `pensoft:bdj.14.e161845` [UNINOMIAL] General information of the «Polyplacophora» Collection
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ia. Both new species are members of the «ornata» subclade within the beddomei clade. The
- `pensoft:mycokeys.110.134132` [UNINOMIAL] omyces lepidopterorum gen. et sp. nov. («Hypocreales», Polycephalomycetaceae) from Yunnan Pro
- `pensoft:bdj.14.e186195` [UNINOMIAL] ave been consolidated through the World «Amphipoda» Database (WAD), part of the World Regis
- `pensoft:phytokeys.279.207098` [UNINOMIAL] d micromorphology of Imperata (Poaceae, «Andropogoneae») from Brazil and their taxonomic signif
- `pensoft:bdj.12.e134521` [UNINOMIAL] «Chiton» species belonging to the genus Ischnoch
- `pensoft:mycokeys.124.172775` [UNINOMIAL] site is the second member of the series «Hainanici» in section Cavernicolarum of subgenus N
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Scuttle flies («Diptera», Phoridae) collected by mosquito trap f
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Mortierellaceae belongs to «Mortierellomycota», Mortierellomycotina, Mortierellomycete
- `pensoft:zookeys.1236.145914` [UNINOMIAL] tly, a new genus and two new species of «Metrodolrinae» from China are described and illustrate
- `pensoft:zookeys.1225.125030` [UNINOMIAL] lity of both species was similar (meanP.«scaber» = 0.54 m, meanA.versicolor = 0.57 m; pE
- `pensoft:zookeys.1268.173464` [UNINOMIAL] a. Currently, there are four species of «Cristaria» recorded in China: C. truncata Dang, 19
- `pensoft:zookeys.1214.132950` [UNINOMIAL] ription of Peltidium nayarit (Copepoda, «Harpaticoida», Peltidiidae) and a new record at Revil
- `pensoft:mycokeys.123.160960` [ABBREVIATED] n addition, a comprehensive analysis of «D. eschscholtzii»’s worldwide host distribution revealed 
- `pensoft:mycokeys.133.187172` [UNINOMIAL] f five novel Trichoderma (Hypocreaceae, «Hypocreales») species isolated from decaying wood in
- `pensoft:mycokeys.107.122026` [UNINOMIAL] «Pestalotiopsis» fungi are widely distributed all over t
- `pensoft:zookeys.1275.178507` [UNINOMIAL]  Strand, 1928; Cnemaspis Strauch, 1887; «Cyrtodactylus (Geckoella)» Gray, 1827; Dravidogecko Smith, 1993; t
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
