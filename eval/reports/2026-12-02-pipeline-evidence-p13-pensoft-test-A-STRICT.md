# pipeline-evidence-p13 on pensoft / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 200

Finder: pipeline 0.1.0-SNAPSHOT, config `aa89f38b7b9a9177fbc2f2caccd93936b7f0993896657858edcad16af33dc4d5`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 2295 recorded false positives, 500 of 2370 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 578 (BOLD_BIN 578)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 36825 | 2295 | 2370 | 0.941 | 0.940 | 0.940 |
| &nbsp;&nbsp;block:ABSTRACT | 1495 | 52 | 65 | 0.966 | 0.958 | 0.962 |
| &nbsp;&nbsp;block:CAPTION | 3118 | 143 | 110 | 0.956 | 0.966 | 0.961 |
| &nbsp;&nbsp;block:FOOTNOTE | 17 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:HEADING | 920 | 46 | 135 | 0.952 | 0.872 | 0.910 |
| &nbsp;&nbsp;block:PARAGRAPH | 20751 | 1908 | 1283 | 0.916 | 0.942 | 0.929 |
| &nbsp;&nbsp;block:TABLE_CELL | 10050 | 138 | 688 | 0.986 | 0.936 | 0.961 |
| &nbsp;&nbsp;block:TITLE | 474 | 8 | 89 | 0.983 | 0.842 | 0.907 |
| &nbsp;&nbsp;kind:ABBREVIATED | 13598 | 74 | 443 | 0.995 | 0.968 | 0.981 |
| &nbsp;&nbsp;kind:BINOMIAL | 12385 | 393 | 59 | 0.969 | 0.995 | 0.982 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 19 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 456 | 9 | 86 | 0.981 | 0.841 | 0.906 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10386 | 1800 | 1782 | 0.852 | 0.854 | 0.853 |
| &nbsp;&nbsp;lang:en | 31913 | 2186 | 2041 | 0.936 | 0.940 | 0.938 |
| &nbsp;&nbsp;lang:und | 4912 | 109 | 329 | 0.978 | 0.937 | 0.957 |
| acts | 299 | 176 | 12 | 0.629 | 0.961 | 0.761 |
| contexts | 284 | 831 | 1328 | 0.255 | 0.176 | 0.208 |
| main subject | 438 | 456 | 15 | 0.490 | 0.967 | 0.650 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 222

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 32676 | 33762 | 0.968 |
| &nbsp;&nbsp;kind:ABBREVIATED | 12604 | 13598 | 0.927 |
| &nbsp;&nbsp;kind:BINOMIAL | 12296 | 12313 | 0.999 |
| &nbsp;&nbsp;kind:TRINOMIAL | 447 | 450 | 0.993 |
| &nbsp;&nbsp;kind:UNINOMIAL | 7329 | 7401 | 0.990 |

## False positives (30 of 2295 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] yceraldehyde-3-phosphate dehydrogenase («GAPDH»), isocitrate dehydrogenase (IDH), cytos
- `pensoft:bdj.14.e191590` [UNINOMIAL] We are grateful to «Familia» Nikola Ltd. (Sofia), a Bulgarian muesli
- `pensoft:zookeys.1196.117947` [BINOMIAL] Agarwal I (2024) Two new species of the «Cnemaspis galaxia» complex (Squamata, Gekkonidae) from the
- `pensoft:mycokeys.110.134132` [BINOMIAL] -C (2024) Interesting mycoparasites and «Paradingleyomyces lepidopterorum» gen. et sp. nov. (Hypocreales, Polyceph
- `pensoft:zookeys.1279.188050` [BINOMIAL]  AV, Le MD, Ziegler T, Nguyen TQ (2026) «Sphenomorphus puhoatensis» (Squamata, Scincidae), a new skink from
- `pensoft:phytokeys.279.207098` [UNINOMIAL] ve recovered the genus as sister to the «Apocopis»–Germainia–Pogonatherum clade, supportin
- `pensoft:bdj.12.e134521` [UNINOMIAL] hnochiton species. A I. boninensis from «Jeju», dorsal view; B I. boninensis from Jeju
- `pensoft:mycokeys.124.172775` [UNINOMIAL] ang W-Y, Wang X-C (2025) New species of «Aspergillus» in sections Cavernicolarum and Nigri fr
- `pensoft:mycokeys.125.168474` [UNINOMIAL]  combined multi-locus (SSU-ITS-LSU-RPB1-«Act») phylogenetic analyses with detailed mo
- `pensoft:zookeys.1236.145914` [UNINOMIAL] al phylogenomics of pygmy grasshoppers («Orthoptera», Tetrigidae, Metrodorinae): description
- `pensoft:zookeys.1225.125030` [UNINOMIAL] aviour of terrestrial isopods (Isopoda, «Oniscidea»): a field experiment. In: Tuf IH, Tajov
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
- `pensoft:zookeys.1210.125611` [BINOMIAL] on map are also provided for species of «Amemboa occurring» in China.
- `pensoft:phytokeys.280.206680` [UNINOMIAL] species of Cucurbitaceae from Kenya and «Tanzania», is described and illustrated. It was p
- `pensoft:bdj.12.e119481` [UNINOMIAL] lbous attachment at the terminus of the «U-shaped» section at the point at which the duct 
- `pensoft:zookeys.1216.128080` [UNINOMIAL]  Cong P (2024) A new epigean species of «Trichopeltis» Pocock, 1894 from southwest China (Dipl

## False negatives (30 of 2370 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] core Zygaenoidea, possibly as sister to «Douglasioidea». However, given the long branches leadi
- `pensoft:bdj.14.e161845` [UNINOMIAL] General information of the «Polyplacophora» Collection
- `pensoft:bdj.12.e118010` [UNINOMIAL] «Orthoptera» are a diverse group of herbivorous inse
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ecies of the Cnemaspis galaxia complex («Squamata», Gekkonidae) from the eastern slopes of
- `pensoft:mycokeys.110.134132` [UNINOMIAL] omyces lepidopterorum gen. et sp. nov. («Hypocreales», Polycephalomycetaceae) from Yunnan Pro
- `pensoft:bdj.14.e186195` [UNINOMIAL] ave been consolidated through the World «Amphipoda» Database (WAD), part of the World Regis
- `pensoft:zookeys.1279.188050` [UNINOMIAL] Sphenomorphus puhoatensis («Squamata», Scincidae), a new skink from Nghe An P
- `pensoft:phytokeys.279.207098` [UNINOMIAL] d micromorphology of Imperata (Poaceae, «Andropogoneae») from Brazil and their taxonomic signif
- `pensoft:bdj.12.e134521` [UNINOMIAL] axonomy of Korean Ischnochiton species («Polyplacophora», Ischnochitonidae) based on a combined 
- `pensoft:mycokeys.124.172775` [UNINOMIAL] site is the second member of the series «Hainanici» in section Cavernicolarum of subgenus N
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Scuttle flies («Diptera», Phoridae) collected by mosquito trap f
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Unveiling species diversity within «Mortierellomycota» from China X: Three new species in Linn
- `pensoft:zookeys.1236.145914` [UNINOMIAL] y grasshoppers (Orthoptera, Tetrigidae, «Metrodorinae»): descriptions of a new genus, two new 
- `pensoft:zookeys.1225.125030` [UNINOMIAL] ering behaviour of terrestrial isopods («Isopoda», Oniscidea): a field experiment
- `pensoft:zookeys.1268.173464` [UNINOMIAL] ision of the freshwater mussel subtribe «Cristariina» (Bivalvia, Unionidae) in China: descrip
- `pensoft:zookeys.1214.132950` [UNINOMIAL] ription of Peltidium nayarit (Copepoda, «Harpaticoida», Peltidiidae) and a new record at Revil
- `pensoft:mycokeys.123.160960` [UNINOMIAL] The stromata of «Daldinia» fungi are prominent and persistent, oft
- `pensoft:phytokeys.251.135126` [UNINOMIAL] Primulina, Tribe Trichosporeae, Subfam. «Didymocarpoideae», Gesneriaceae, have large, striking bra
- `pensoft:mycokeys.133.187172` [UNINOMIAL] f five novel Trichoderma (Hypocreaceae, «Hypocreales») species isolated from decaying wood in
- `pensoft:mycokeys.107.122026` [UNINOMIAL] «Pestalotiopsis» fungi are widely distributed all over t
- `pensoft:zookeys.1275.178507` [UNINOMIAL] Geckoella) nebulosus complex (Reptilia, «Squamata») from Nepal
- `pensoft:phytokeys.251.137015` [UNINOMIAL] her (Airy Shaw 1935, 1959). In the ser. «Longifiles», except our new species, only two other
- `pensoft:zookeys.1265.168108` [UNINOMIAL] Paragomphus alami sp. nov. («Odonata», Gomphidae): a new dragonfly species de
- `pensoft:phytokeys.257.153202` [UNINOMIAL]  recognized and 67 species are endemic. «Silene» taxa can be found throughout the countr
- `pensoft:zookeys.1232.142699` [UNINOMIAL] ith the description of one new species («Acari», Hydrachnidia)
- `pensoft:zookeys.1258.168452` [UNINOMIAL] Monomicrocaryon trimarginalis sp. nov. («Ciliophora», Hypotricha), a new soil ciliate specie
- `pensoft:mycokeys.128.178090` [UNINOMIAL] ted the family as incertae sedis within «Xylariomycetidae», whereas later studies (Hyde et al. 202
- `pensoft:phytokeys.270.174879` [UNINOMIAL] ult to separate and reconstruct, making «Impatiens» one of the most taxonomically challengi
- `pensoft:mycokeys.134.187344` [UNINOMIAL] ungi (AMF), that produce glomoid spores «sensu» Morton and Redecker (2001). This order 
- `pensoft:zookeys.1210.125611` [UNINOMIAL] ina, with description of a new species («Hemiptera», Heteroptera, Gerridae)
