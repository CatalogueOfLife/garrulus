# pipeline-base-p2 on pensoft / test (mode A, match STRICT)

Date: 2026-12-02

Documents: 200

Finder: pipeline 0.1.0-SNAPSHOT, config `b23d6b07c7c9b6f3977c6edefa84cb16dc2a2b824e48c319cd51ba65c2604f1a`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1553 recorded false positives, 500 of 1856 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 578 (BOLD_BIN 578)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 37339 | 1553 | 1856 | 0.960 | 0.953 | 0.956 |
| &nbsp;&nbsp;block:ABSTRACT | 1508 | 50 | 52 | 0.968 | 0.967 | 0.967 |
| &nbsp;&nbsp;block:CAPTION | 3094 | 75 | 134 | 0.976 | 0.958 | 0.967 |
| &nbsp;&nbsp;block:FOOTNOTE | 17 | 3 | 0 | 0.850 | 1.000 | 0.919 |
| &nbsp;&nbsp;block:HEADING | 1025 | 39 | 30 | 0.963 | 0.972 | 0.967 |
| &nbsp;&nbsp;block:PARAGRAPH | 20858 | 1194 | 1176 | 0.946 | 0.947 | 0.946 |
| &nbsp;&nbsp;block:TABLE_CELL | 10289 | 176 | 449 | 0.983 | 0.958 | 0.971 |
| &nbsp;&nbsp;block:TITLE | 548 | 16 | 15 | 0.972 | 0.973 | 0.972 |
| &nbsp;&nbsp;kind:ABBREVIATED | 13512 | 88 | 529 | 0.994 | 0.962 | 0.978 |
| &nbsp;&nbsp;kind:BINOMIAL | 12372 | 275 | 72 | 0.978 | 0.994 | 0.986 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 8 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 444 | 15 | 98 | 0.967 | 0.819 | 0.887 |
| &nbsp;&nbsp;kind:UNINOMIAL | 11011 | 1167 | 1157 | 0.904 | 0.905 | 0.905 |
| &nbsp;&nbsp;lang:en | 32248 | 1425 | 1706 | 0.958 | 0.950 | 0.954 |
| &nbsp;&nbsp;lang:und | 5091 | 128 | 150 | 0.975 | 0.971 | 0.973 |
| acts | 303 | 148 | 8 | 0.672 | 0.974 | 0.795 |
| contexts | 284 | 905 | 1328 | 0.239 | 0.176 | 0.203 |
| main subject | 429 | 505 | 24 | 0.459 | 0.947 | 0.619 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 262

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 32538 | 33706 | 0.965 |
| &nbsp;&nbsp;kind:ABBREVIATED | 12693 | 13512 | 0.939 |
| &nbsp;&nbsp;kind:BINOMIAL | 12040 | 12300 | 0.979 |
| &nbsp;&nbsp;kind:TRINOMIAL | 425 | 438 | 0.970 |
| &nbsp;&nbsp;kind:UNINOMIAL | 7380 | 7456 | 0.990 |

## False positives (30 of 1553 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] pport, and were placed near the base of «Apoditrysia», distantly from the core Zygaenoidea, p
- `pensoft:bdj.14.e161845` [BINOMIAL] llection data available in the GBIF and «OBIS biodiversity» databases. The collection consists of s
- `pensoft:bdj.12.e118010` [BINOMIAL] f 420 specimens covering all the eleven «Orthoptera families» occurring in Portugal. Specimens were c
- `pensoft:zookeys.1196.117947` [BINOMIAL] Agarwal I (2024) Two new species of the «Cnemaspis galaxia» complex (Squamata, Gekkonidae) from the
- `pensoft:mycokeys.110.134132` [BINOMIAL] -C (2024) Interesting mycoparasites and «Paradingleyomyces lepidopterorum» gen. et sp. nov. (Hypocreales, Polyceph
- `pensoft:bdj.14.e186195` [UNINOMIAL] «Antonina» Badalucco, Sabrina Lo Brutto, Jean-Clau
- `pensoft:zookeys.1279.188050` [BINOMIAL]  AV, Le MD, Ziegler T, Nguyen TQ (2026) «Sphenomorphus puhoatensis» (Squamata, Scincidae), a new skink from
- `pensoft:phytokeys.279.207098` [UNINOMIAL] nus as sister to the Apocopis–Germainia–«Pogonatherum» clade, supporting its placement in Germ
- `pensoft:mycokeys.124.172775` [UNINOMIAL] ang W-Y, Wang X-C (2025) New species of «Aspergillus» in sections Cavernicolarum and Nigri fr
- `pensoft:bdj.14.e180342` [UNINOMIAL] and regionally (Kagiampaki et al. 2011, «Lazarina» et al. 2019, Panitsa et al. 2021).
- `pensoft:zookeys.1244.146861` [UNINOMIAL]  Oboňa J (2025) Scuttle flies (Diptera, «Phoridae») collected by mosquito trap from Košice
- `pensoft:mycokeys.125.168474` [UNINOMIAL]  that combined multi-locus (SSU-ITS-LSU-«RPB»1-Act) phylogenetic analyses with detail
- `pensoft:zookeys.1236.145914` [UNINOMIAL] al phylogenomics of pygmy grasshoppers («Orthoptera», Tetrigidae, Metrodorinae): description
- `pensoft:zookeys.1225.125030` [UNINOMIAL] ering behaviour of terrestrial isopods («Isopoda», Oniscidea): a field experiment. In: Tu
- `pensoft:zookeys.1268.173464` [UNINOMIAL] freshwater mussel subtribe Cristariina («Bivalvia», Unionidae) in China: description of a 
- `pensoft:zookeys.1214.132950` [BINOMIAL] z J (2024) Complementary description of «Peltidium nayarit» (Copepoda, Harpaticoida, Peltidiidae) a
- `pensoft:mycokeys.123.160960` [UNINOMIAL] ification of new species and records of «Daldinia» (Hypoxylaceae, Xylariales) from Guizhou
- `pensoft:phytokeys.251.135126` [BINOMIAL] , He S-T, Wen F, Bai X-X, Li M-J (2025) «Primulina xingyiensis» (Gesneriaceae), a new species in the ka
- `pensoft:mycokeys.133.187172` [UNINOMIAL] c species traditionally assigned to the «Viride» clade. Phylogenetic analyses recovered 
- `pensoft:mycokeys.107.122026` [BINOMIAL] «Pestalotiopsis fungi» are widely distributed all over the wor
- `pensoft:zookeys.1275.178507` [BINOMIAL]  Nepal revealed by a new species of the «Cyrtodactylus (Geckoella) nebulosus» complex (Reptilia, Squamata) from Nepal
- `pensoft:phytokeys.251.137015` [BINOMIAL] Y, Wang B-M, Huang Y-S, Tong Y-H (2025) «Agapetes hongheensis» (Ericaceae), a new species from Yunnan,
- `pensoft:zookeys.1265.168108` [BINOMIAL]  B, Abdalla A, Masri M, Elfaki E (2025) «Paragomphus alami» sp. nov. (Odonata, Gomphidae): a new dr
- `pensoft:phytokeys.257.153202` [BINOMIAL] g H-C (2025) Taxonomic clarification of «Silene dawoensis» (Caryophyllaceae): synonymization with 
- `pensoft:zookeys.1232.142699` [UNINOMIAL] «Isparta», Yazılıkanyon Tabiat Parkı, stream
- `pensoft:zookeys.1258.168452` [ABBREVIATED] ov. is placed within a clade containing «M. euglenivorum» euglenivorum and species belonging to Q
- `pensoft:mycokeys.128.178090` [UNINOMIAL] ovelties and phylogenetic insights into «Cainiaceae» (Xylariales, Sordariomycetes) associate
- `pensoft:phytokeys.270.174879` [BINOMIAL] n Y, Yang H, Liu C, Song X, Ma S (2026) «Impatiens longcanggouensis» (Balsaminaceae): a new species from Sic
- `pensoft:mycokeys.134.187344` [UNINOMIAL] M, Janik P, Zubek S (2026) A new genus («Durabilispora») and two new species (D. carpatica, Dom
- `pensoft:zookeys.1210.125611` [UNINOMIAL]  Jin Z, Ye Z (2024) Taxonomic review of «Amemboa» Esaki, 1925 from China, with descriptio

## False negatives (30 of 1856 recorded)

- `pensoft:bdj.14.e161845` [BINOMIAL] «Nutallochiton martiali»
- `pensoft:bdj.12.e118010` [UNINOMIAL] f 420 specimens covering all the eleven «Orthoptera» families occurring in Portugal. Specime
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ia. Both new species are members of the «ornata» subclade within the beddomei clade. The
- `pensoft:mycokeys.110.134132` [UNINOMIAL] omyces lepidopterorum gen. et sp. nov. («Hypocreales», Polycephalomycetaceae) from Yunnan Pro
- `pensoft:bdj.14.e186195` [UNINOMIAL] he keywords “amphipod*”, “peracarid*”, “«crustacea»*”, “checklist" in combination with the 
- `pensoft:phytokeys.279.207098` [UNINOMIAL] Imperata Cirillo (Poaceae, «Andropogoneae») is a cosmopolitan grass genus with app
- `pensoft:bdj.12.e134521` [UNINOMIAL] «Chiton» species belonging to the genus Ischnoch
- `pensoft:mycokeys.124.172775` [UNINOMIAL] i in section Cavernicolarum of subgenus «Nidulantes», while A. xishuangbannaensis from a tro
- `pensoft:bdj.14.e180342` [UNINOMIAL] a), Centaurea (5.2%), Limonium (5%) and «Allium» (4.4%) (Dimopoulos et al. 2024).
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Phorid flies («Diptera»: Phoridae) belong to the suborder Cyclo
- `pensoft:mycokeys.125.168474` [UNINOMIAL] , followed by Linnemannia with 24, then «Podia» and Entomortierella in equal third plac
- `pensoft:zookeys.1236.145914` [UNINOMIAL] tly, a new genus and two new species of «Metrodolrinae» from China are described and illustrate
- `pensoft:zookeys.1225.125030` [UNINOMIAL] h the 400 individuals of P. scaber. The «Armadillidium» colour group selection was carried out 
- `pensoft:zookeys.1268.173464` [UNINOMIAL] Although the subtribe «Cristariina» in China has been recently revised, tax
- `pensoft:zookeys.1214.132950` [UNINOMIAL] ription of Peltidium nayarit (Copepoda, «Harpaticoida», Peltidiidae) and a new record at Revil
- `pensoft:mycokeys.123.160960` [ABBREVIATED] n addition, a comprehensive analysis of «D. eschscholtzii»’s worldwide host distribution revealed 
- `pensoft:mycokeys.133.187172` [UNINOMIAL] f five novel Trichoderma (Hypocreaceae, «Hypocreales») species isolated from decaying wood in
- `pensoft:mycokeys.107.122026` [UNINOMIAL] «Pestalotiopsis» fungi are widely distributed all over t
- `pensoft:zookeys.1275.178507` [UNINOMIAL] , 2023a, 2023b; Narayanan et al. 2022). «Geckoella» corresponds to the triedrus clade withi
- `pensoft:phytokeys.251.137015` [TRINOMIAL] Agapetes hongheensis is assigned to «Agapetes ser. Longifiles» Airy Shaw (1935: 25), which is characte
- `pensoft:zookeys.1265.168108` [UNINOMIAL] raits with P. elpidius Ris, 1921 as the «elpidius»-group. This informal grouping does not 
- `pensoft:phytokeys.257.153202` [UNINOMIAL]  recognized and 67 species are endemic. «Silene» taxa can be found throughout the countr
- `pensoft:zookeys.1232.142699` [UNINOMIAL] ith the description of one new species («Acari», Hydrachnidia)
- `pensoft:zookeys.1258.168452` [ABBREVIATED] ov. is placed within a clade containing «M. euglenivorum euglenivorum» and species belonging to Quadristicha i
- `pensoft:phytokeys.270.174879` [UNINOMIAL] ult to separate and reconstruct, making «Impatiens» one of the most taxonomically challengi
- `pensoft:bdj.12.e116039` [UNINOMIAL] hat prey on specific organisms, such as «Cnidaria», exhibit morphological modifications in
- `pensoft:mycokeys.134.187344` [UNINOMIAL] ungi (AMF), that produce glomoid spores «sensu» Morton and Redecker (2001). This order 
- `pensoft:zookeys.1210.125611` [UNINOMIAL] on map are also provided for species of «Amemboa» occurring in China.
- `pensoft:phytokeys.280.206680` [UNINOMIAL]  E of Jilore forest station, alt. 60 m, «Cynometra» forest with Encephalartos hildebrandtii
- `pensoft:bdj.12.e119481` [UNINOMIAL] CBI COI database. Due to the absence of «Clavicornaltica» sequences in the NCBI COI database, the
