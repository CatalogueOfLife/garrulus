# pipeline-shape-p1 on pensoft / test (mode A, match STRICT)

Date: 2026-12-01

Documents: 200

Finder: pipeline 0.1.0-SNAPSHOT, config `0574406e7cff54e3c579cc41939e066e4cc300344a7f60b34489957301db89bf`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 2278 recorded false positives, 500 of 2506 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 578 (BOLD_BIN 578)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 36689 | 2278 | 2506 | 0.942 | 0.936 | 0.939 |
| &nbsp;&nbsp;block:ABSTRACT | 1475 | 87 | 85 | 0.944 | 0.946 | 0.945 |
| &nbsp;&nbsp;block:CAPTION | 3058 | 71 | 170 | 0.977 | 0.947 | 0.962 |
| &nbsp;&nbsp;block:FOOTNOTE | 17 | 2 | 0 | 0.895 | 1.000 | 0.944 |
| &nbsp;&nbsp;block:HEADING | 1004 | 67 | 51 | 0.937 | 0.952 | 0.944 |
| &nbsp;&nbsp;block:PARAGRAPH | 20451 | 1693 | 1583 | 0.924 | 0.928 | 0.926 |
| &nbsp;&nbsp;block:TABLE_CELL | 10158 | 331 | 580 | 0.968 | 0.946 | 0.957 |
| &nbsp;&nbsp;block:TITLE | 526 | 27 | 37 | 0.951 | 0.934 | 0.943 |
| &nbsp;&nbsp;kind:ABBREVIATED | 13343 | 84 | 698 | 0.994 | 0.950 | 0.972 |
| &nbsp;&nbsp;kind:BINOMIAL | 12285 | 222 | 159 | 0.982 | 0.987 | 0.985 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 46 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 448 | 8 | 94 | 0.982 | 0.827 | 0.898 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10613 | 1918 | 1555 | 0.847 | 0.872 | 0.859 |
| &nbsp;&nbsp;lang:en | 31631 | 1977 | 2323 | 0.941 | 0.932 | 0.936 |
| &nbsp;&nbsp;lang:und | 5058 | 301 | 183 | 0.944 | 0.965 | 0.954 |
| acts | 301 | 169 | 10 | 0.640 | 0.968 | 0.771 |
| contexts | 284 | 889 | 1328 | 0.242 | 0.176 | 0.204 |
| main subject | 437 | 522 | 16 | 0.456 | 0.965 | 0.619 |

Gold names inside a longer rejected candidate (absorbed): 231

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 32325 | 33199 | 0.974 |
| &nbsp;&nbsp;kind:ABBREVIATED | 12488 | 13343 | 0.936 |
| &nbsp;&nbsp;kind:BINOMIAL | 12210 | 12213 | 1.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 442 | 442 | 1.000 |
| &nbsp;&nbsp;kind:UNINOMIAL | 7185 | 7201 | 0.998 |

## False positives (30 of 2278 recorded)

- `pensoft:zookeys.1291.204651` [ABBREVIATED] Academic editor: Erik «J. van» Nieukerken
- `pensoft:bdj.14.e161845` [UNINOMIAL] g authors: Jeremías Benjamín Norambuena «Molina» (jenorambuena@udec.cl), Laura Tavera Ma
- `pensoft:bdj.12.e118010` [BINOMIAL] et al. 2016). Studies on the Portuguese «Orthoptera fauna» have been published in a very scattered
- `pensoft:bdj.14.e191590` [UNINOMIAL]  a resident Golden jackal (Canis aureus «Linnaeus», 1758) family group
- `pensoft:zookeys.1196.117947` [BINOMIAL] Agarwal I (2024) Two new species of the «Cnemaspis galaxia» complex (Squamata, Gekkonidae) from the
- `pensoft:mycokeys.110.134132` [BINOMIAL] -C (2024) Interesting mycoparasites and «Paradingleyomyces lepidopterorum» gen. et sp. nov. (Hypocreales, Polyceph
- `pensoft:bdj.14.e186195` [UNINOMIAL] «Antonina» Badalucco, Sabrina Lo Brutto, Jean-Clau
- `pensoft:zookeys.1279.188050` [BINOMIAL]  AV, Le MD, Ziegler T, Nguyen TQ (2026) «Sphenomorphus puhoatensis» (Squamata, Scincidae), a new skink from
- `pensoft:phytokeys.279.207098` [UNINOMIAL] ve recovered the genus as sister to the «Apocopis»–Germainia–Pogonatherum clade, supportin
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
- `pensoft:zookeys.1232.142699` [BINOMIAL] nclature follows Gerecke et al. (2016). «The holotype» of the new species is deposited in Natu
- `pensoft:zookeys.1258.168452` [BINOMIAL] ) Morphology and molecular phylogeny of «Monomicrocaryon trimarginalis» sp. nov. (Ciliophora, Hypotricha), a ne
- `pensoft:mycokeys.128.178090` [UNINOMIAL] rsity-rich regions, such as Sichuan and «Yunnan» Provinces in China, have notably increa
- `pensoft:phytokeys.270.174879` [BINOMIAL] n Y, Yang H, Liu C, Song X, Ma S (2026) «Impatiens longcanggouensis» (Balsaminaceae): a new species from Sic
- `pensoft:bdj.12.e116039` [UNINOMIAL] h (Palombi 1926, Bush 1966, Bilio 1967, «Murina» 1981, Watzin 1983, Watzin 1985, Watzin 

## False negatives (30 of 2506 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] core Zygaenoidea, possibly as sister to «Douglasioidea». However, given the long branches leadi
- `pensoft:bdj.14.e161845` [UNINOMIAL] tries, respectively. Additionally, four «Polyplacophora» samples originate from countries, such 
- `pensoft:bdj.12.e118010` [UNINOMIAL] et al. 2016). Studies on the Portuguese «Orthoptera» fauna have been published in a very sca
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ia. Both new species are members of the «ornata» subclade within the beddomei clade. The
- `pensoft:mycokeys.110.134132` [UNINOMIAL] omyces lepidopterorum gen. et sp. nov. («Hypocreales», Polycephalomycetaceae) from Yunnan Pro
- `pensoft:bdj.14.e186195` [UNINOMIAL] he keywords “amphipod*”, “peracarid*”, “«crustacea»*”, “checklist" in combination with the 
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
- `pensoft:phytokeys.251.137015` [UNINOMIAL] her (Airy Shaw 1935, 1959). In the ser. «Longifiles», except our new species, only two other
- `pensoft:zookeys.1265.168108` [UNINOMIAL] raits with P. elpidius Ris, 1921 as the «elpidius»-group. This informal grouping does not 
- `pensoft:phytokeys.257.153202` [UNINOMIAL]  recognized and 67 species are endemic. «Silene» taxa can be found throughout the countr
- `pensoft:zookeys.1232.142699` [UNINOMIAL] ith the description of one new species («Acari», Hydrachnidia)
- `pensoft:zookeys.1258.168452` [UNINOMIAL] yon trimarginalis sp. nov. (Ciliophora, «Hypotricha»), a new soil ciliate species from South
- `pensoft:mycokeys.128.178090` [UNINOMIAL] ted the family as incertae sedis within «Xylariomycetidae», whereas later studies (Hyde et al. 202
- `pensoft:phytokeys.270.174879` [UNINOMIAL] ult to separate and reconstruct, making «Impatiens» one of the most taxonomically challengi
- `pensoft:mycokeys.134.187344` [UNINOMIAL] ungi (AMF), that produce glomoid spores «sensu» Morton and Redecker (2001). This order 
- `pensoft:zookeys.1210.125611` [UNINOMIAL] on map are also provided for species of «Amemboa» occurring in China.
- `pensoft:phytokeys.280.206680` [UNINOMIAL]  E of Jilore forest station, alt. 60 m, «Cynometra» forest with Encephalartos hildebrandtii
- `pensoft:bdj.12.e119481` [UNINOMIAL] leoptera; family: Chrysomelidae; genus: «Clavicornaltica»; specificEpithet: mataikanensis; taxonR
