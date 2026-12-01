# pipeline-nognf on pensoft / test (mode A, match STRICT)

Date: 2026-12-01

Documents: 200

Finder: pipeline 0.1.0-SNAPSHOT, config `ffd95af37019bc7ea86a8a9113d47c9cb4eb8814d77ac6ff064ba0a056e45cba`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1666 recorded false positives, 500 of 2735 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 578 (BOLD_BIN 578)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 36460 | 1666 | 2735 | 0.956 | 0.930 | 0.943 |
| &nbsp;&nbsp;block:ABSTRACT | 1474 | 83 | 86 | 0.947 | 0.945 | 0.946 |
| &nbsp;&nbsp;block:CAPTION | 3047 | 71 | 181 | 0.977 | 0.944 | 0.960 |
| &nbsp;&nbsp;block:FOOTNOTE | 17 | 1 | 0 | 0.944 | 1.000 | 0.971 |
| &nbsp;&nbsp;block:HEADING | 952 | 70 | 103 | 0.932 | 0.902 | 0.917 |
| &nbsp;&nbsp;block:PARAGRAPH | 20330 | 995 | 1704 | 0.953 | 0.923 | 0.938 |
| &nbsp;&nbsp;block:TABLE_CELL | 10122 | 412 | 616 | 0.961 | 0.943 | 0.952 |
| &nbsp;&nbsp;block:TITLE | 518 | 34 | 45 | 0.938 | 0.920 | 0.929 |
| &nbsp;&nbsp;kind:ABBREVIATED | 13249 | 65 | 792 | 0.995 | 0.944 | 0.969 |
| &nbsp;&nbsp;kind:BINOMIAL | 12278 | 245 | 166 | 0.980 | 0.987 | 0.984 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 45 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 311 | 5 | 231 | 0.984 | 0.574 | 0.725 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10622 | 1306 | 1546 | 0.891 | 0.873 | 0.882 |
| &nbsp;&nbsp;lang:en | 31430 | 1435 | 2524 | 0.956 | 0.926 | 0.941 |
| &nbsp;&nbsp;lang:und | 5030 | 231 | 211 | 0.956 | 0.960 | 0.958 |
| acts | 299 | 145 | 12 | 0.673 | 0.961 | 0.792 |
| contexts | 284 | 844 | 1328 | 0.252 | 0.176 | 0.207 |
| main subject | 429 | 502 | 24 | 0.461 | 0.947 | 0.620 |

Gold names inside a longer rejected candidate (absorbed): 127

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 32278 | 32977 | 0.979 |
| &nbsp;&nbsp;kind:ABBREVIATED | 12567 | 13249 | 0.949 |
| &nbsp;&nbsp;kind:BINOMIAL | 12203 | 12206 | 1.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 305 | 305 | 1.000 |
| &nbsp;&nbsp;kind:UNINOMIAL | 7203 | 7217 | 0.998 |

## False positives (30 of 1666 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] Alucita hexadactyla «Linnaeus», 1758
- `pensoft:bdj.14.e161845` [UNINOMIAL] g authors: Jeremías Benjamín Norambuena «Molina» (jenorambuena@udec.cl), Laura Tavera Ma
- `pensoft:bdj.12.e118010` [UNINOMIAL] or focusing on certain Orthoptera taxa («Pina» et al. 2017). Although some of these mo
- `pensoft:bdj.14.e191590` [UNINOMIAL]  a resident Golden jackal (Canis aureus «Linnaeus», 1758) family group
- `pensoft:zookeys.1196.117947` [BINOMIAL] Agarwal I (2024) Two new species of the «Cnemaspis galaxia» complex (Squamata, Gekkonidae) from the
- `pensoft:mycokeys.110.134132` [UNINOMIAL] of a white subiculum on the stromata of «Ophiocordyceps» cf. cochlidiicola. Perithecia are produ
- `pensoft:bdj.14.e186195` [UNINOMIAL] «Antonina» Badalucco, Sabrina Lo Brutto, Jean-Clau
- `pensoft:zookeys.1279.188050` [BINOMIAL]  AV, Le MD, Ziegler T, Nguyen TQ (2026) «Sphenomorphus puhoatensis» (Squamata, Scincidae), a new skink from
- `pensoft:phytokeys.279.207098` [UNINOMIAL] ve recovered the genus as sister to the «Apocopis»–Germainia–Pogonatherum clade, supportin
- `pensoft:bdj.12.e134521` [UNINOMIAL] Ischnochiton comptus («Gould», 1859)
- `pensoft:mycokeys.124.172775` [UNINOMIAL] ang W-Y, Wang X-C (2025) New species of «Aspergillus» in sections Cavernicolarum and Nigri fr
- `pensoft:bdj.14.e180342` [UNINOMIAL] and regionally (Kagiampaki et al. 2011, «Lazarina» et al. 2019, Panitsa et al. 2021).
- `pensoft:zookeys.1244.146861` [UNINOMIAL]  Oboňa J (2025) Scuttle flies (Diptera, «Phoridae») collected by mosquito trap from Košice
- `pensoft:mycokeys.125.168474` [UNINOMIAL] cota from China X: Three new species in «Linnemannia» and one in Mortierella. MycoKeys 125: 2
- `pensoft:zookeys.1236.145914` [UNINOMIAL] al phylogenomics of pygmy grasshoppers («Orthoptera», Tetrigidae, Metrodorinae): description
- `pensoft:zookeys.1225.125030` [UNINOMIAL] aviour of terrestrial isopods (Isopoda, «Oniscidea»): a field experiment. In: Tuf IH, Tajov
- `pensoft:zookeys.1268.173464` [UNINOMIAL] freshwater mussel subtribe Cristariina («Bivalvia», Unionidae) in China: description of a 
- `pensoft:zookeys.1214.132950` [BINOMIAL] z J (2024) Complementary description of «Peltidium nayarit» (Copepoda, Harpaticoida, Peltidiidae) a
- `pensoft:mycokeys.123.160960` [UNINOMIAL] ification of new species and records of «Daldinia» (Hypoxylaceae, Xylariales) from Guizhou
- `pensoft:phytokeys.251.135126` [BINOMIAL] , He S-T, Wen F, Bai X-X, Li M-J (2025) «Primulina xingyiensis» (Gesneriaceae), a new species in the ka
- `pensoft:mycokeys.133.187172` [UNINOMIAL] gibrachiatum, Harzianum, Psychrophilum, «Semiorbis», and Brevicompactum clades. The discove
- `pensoft:mycokeys.107.122026` [UNINOMIAL] morphology and multigene phylogeny from «Hainan» and Yunnan, China
- `pensoft:zookeys.1275.178507` [BINOMIAL]  Nepal revealed by a new species of the «Cyrtodactylus (Geckoella) nebulosus» complex (Reptilia, Squamata) from Nepal
- `pensoft:phytokeys.251.137015` [UNINOMIAL] heensis (Ericaceae), a new species from «Yunnan», China
- `pensoft:zookeys.1265.168108` [BINOMIAL]  B, Abdalla A, Masri M, Elfaki E (2025) «Paragomphus alami» sp. nov. (Odonata, Gomphidae): a new dr
- `pensoft:phytokeys.257.153202` [BINOMIAL] g H-C (2025) Taxonomic clarification of «Silene dawoensis» (Caryophyllaceae): synonymization with 
- `pensoft:zookeys.1232.142699` [ABBREVIATED] cular analysis match the description of «P. vietsi». The latter species, originally describ
- `pensoft:zookeys.1258.168452` [BINOMIAL] ) Morphology and molecular phylogeny of «Monomicrocaryon trimarginalis» sp. nov. (Ciliophora, Hypotricha), a ne
- `pensoft:mycokeys.128.178090` [UNINOMIAL] rsity-rich regions, such as Sichuan and «Yunnan» Provinces in China, have notably increa
- `pensoft:phytokeys.270.174879` [BINOMIAL] n Y, Yang H, Liu C, Song X, Ma S (2026) «Impatiens longcanggouensis» (Balsaminaceae): a new species from Sic

## False negatives (30 of 2735 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] core Zygaenoidea, possibly as sister to «Douglasioidea». However, given the long branches leadi
- `pensoft:bdj.14.e161845` [BINOMIAL] «Nutallochiton martiali»
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ia. Both new species are members of the «ornata» subclade within the beddomei clade. The
- `pensoft:mycokeys.110.134132` [UNINOMIAL] omyces lepidopterorum gen. et sp. nov. («Hypocreales», Polycephalomycetaceae) from Yunnan Pro
- `pensoft:bdj.14.e186195` [UNINOMIAL] he keywords “amphipod*”, “peracarid*”, “«crustacea»*”, “checklist" in combination with the 
- `pensoft:zookeys.1279.188050` [TRINOMIAL] ger); Pareas margaritophorus (Jan); and «Trimeresurus cf. stejnegeri» Schmidt.
- `pensoft:phytokeys.279.207098` [UNINOMIAL] d micromorphology of Imperata (Poaceae, «Andropogoneae») from Brazil and their taxonomic signif
- `pensoft:bdj.12.e134521` [UNINOMIAL] «Chiton» species belonging to the genus Ischnoch
- `pensoft:mycokeys.124.172775` [UNINOMIAL] New species of Aspergillus in sections «Cavernicolarum» and Nigri from terrestrial ecosystems o
- `pensoft:zookeys.1244.146861` [UNINOMIAL] Phorid flies («Diptera»: Phoridae) belong to the suborder Cyclo
- `pensoft:mycokeys.125.168474` [UNINOMIAL] Unveiling species diversity within «Mortierellomycota» from China X: Three new species in Linn
- `pensoft:zookeys.1236.145914` [UNINOMIAL] tly, a new genus and two new species of «Metrodolrinae» from China are described and illustrate
- `pensoft:zookeys.1225.125030` [UNINOMIAL] lity of both species was similar (meanP.«scaber» = 0.54 m, meanA.versicolor = 0.57 m; pE
- `pensoft:zookeys.1268.173464` [UNINOMIAL] ision of the freshwater mussel subtribe «Cristariina» (Bivalvia, Unionidae) in China: descrip
- `pensoft:zookeys.1214.132950` [UNINOMIAL] ription of Peltidium nayarit (Copepoda, «Harpaticoida», Peltidiidae) and a new record at Revil
- `pensoft:mycokeys.123.160960` [ABBREVIATED] n addition, a comprehensive analysis of «D. eschscholtzii»’s worldwide host distribution revealed 
- `pensoft:mycokeys.133.187172` [UNINOMIAL] f five novel Trichoderma (Hypocreaceae, «Hypocreales») species isolated from decaying wood in
- `pensoft:mycokeys.107.122026` [UNINOMIAL] «Pestalotiopsis» fungi are widely distributed all over t
- `pensoft:zookeys.1275.178507` [UNINOMIAL]  Strand, 1928; Cnemaspis Strauch, 1887; «Cyrtodactylus (Geckoella)» Gray, 1827; Dravidogecko Smith, 1993; t
- `pensoft:phytokeys.251.137015` [TRINOMIAL] Agapetes hongheensis is assigned to «Agapetes ser. Longifiles» Airy Shaw (1935: 25), which is characte
- `pensoft:zookeys.1265.168108` [UNINOMIAL] raits with P. elpidius Ris, 1921 as the «elpidius»-group. This informal grouping does not 
- `pensoft:phytokeys.257.153202` [UNINOMIAL]  recognized and 67 species are endemic. «Silene» taxa can be found throughout the countr
- `pensoft:zookeys.1232.142699` [UNINOMIAL] ith the description of one new species («Acari», Hydrachnidia)
- `pensoft:zookeys.1258.168452` [UNINOMIAL] Monomicrocaryon trimarginalis sp. nov. («Ciliophora», Hypotricha), a new soil ciliate specie
- `pensoft:mycokeys.128.178090` [UNINOMIAL] ted the family as incertae sedis within «Xylariomycetidae», whereas later studies (Hyde et al. 202
- `pensoft:phytokeys.270.174879` [UNINOMIAL] ult to separate and reconstruct, making «Impatiens» one of the most taxonomically challengi
- `pensoft:mycokeys.134.187344` [UNINOMIAL] ungi (AMF), that produce glomoid spores «sensu» Morton and Redecker (2001). This order 
- `pensoft:zookeys.1210.125611` [UNINOMIAL] on map are also provided for species of «Amemboa» occurring in China.
- `pensoft:phytokeys.280.206680` [UNINOMIAL]  E of Jilore forest station, alt. 60 m, «Cynometra» forest with Encephalartos hildebrandtii
- `pensoft:bdj.12.e119481` [UNINOMIAL] leoptera; family: Chrysomelidae; genus: «Clavicornaltica»; specificEpithet: mataikanensis; taxonR
