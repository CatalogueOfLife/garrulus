# pipeline-base-g on pensoft / test (mode A, match STRICT)

Date: 2026-12-01

Documents: 200

Finder: pipeline 0.1.0-SNAPSHOT, config `5af6db8ca514bbf0581f1e77a241a66cb2bca27f2c3b550bc6e7b1deba92297c`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1533 recorded false positives, 500 of 2000 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 578 (BOLD_BIN 578)

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 37195 | 1533 | 2000 | 0.960 | 0.949 | 0.955 |
| &nbsp;&nbsp;block:ABSTRACT | 1491 | 43 | 69 | 0.972 | 0.956 | 0.964 |
| &nbsp;&nbsp;block:CAPTION | 3092 | 118 | 136 | 0.963 | 0.958 | 0.961 |
| &nbsp;&nbsp;block:FOOTNOTE | 17 | 3 | 0 | 0.850 | 1.000 | 0.919 |
| &nbsp;&nbsp;block:HEADING | 1013 | 44 | 42 | 0.958 | 0.960 | 0.959 |
| &nbsp;&nbsp;block:PARAGRAPH | 20769 | 1166 | 1265 | 0.947 | 0.943 | 0.945 |
| &nbsp;&nbsp;block:TABLE_CELL | 10269 | 141 | 469 | 0.986 | 0.956 | 0.971 |
| &nbsp;&nbsp;block:TITLE | 544 | 18 | 19 | 0.968 | 0.966 | 0.967 |
| &nbsp;&nbsp;kind:ABBREVIATED | 13500 | 90 | 541 | 0.993 | 0.961 | 0.977 |
| &nbsp;&nbsp;kind:BINOMIAL | 12377 | 236 | 67 | 0.981 | 0.995 | 0.988 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 2 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 410 | 10 | 132 | 0.976 | 0.756 | 0.852 |
| &nbsp;&nbsp;kind:UNINOMIAL | 10908 | 1195 | 1260 | 0.901 | 0.896 | 0.899 |
| &nbsp;&nbsp;lang:en | 32103 | 1356 | 1851 | 0.959 | 0.945 | 0.952 |
| &nbsp;&nbsp;lang:und | 5092 | 177 | 149 | 0.966 | 0.972 | 0.969 |
| acts | 302 | 148 | 9 | 0.671 | 0.971 | 0.794 |
| contexts | 284 | 892 | 1328 | 0.241 | 0.176 | 0.204 |
| main subject | 426 | 506 | 27 | 0.457 | 0.940 | 0.615 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 262

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 32414 | 33566 | 0.966 |
| &nbsp;&nbsp;kind:ABBREVIATED | 12696 | 13500 | 0.940 |
| &nbsp;&nbsp;kind:BINOMIAL | 12045 | 12305 | 0.979 |
| &nbsp;&nbsp;kind:TRINOMIAL | 391 | 404 | 0.968 |
| &nbsp;&nbsp;kind:UNINOMIAL | 7282 | 7357 | 0.990 |

## False positives (30 of 1533 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] d clades: Apoditrysia, Obtectomera, and «Macroheterocera», as summarized by Mitter et al. (2017).
- `pensoft:bdj.14.e161845` [BINOMIAL] llection data available in the GBIF and «OBIS biodiversity» databases. The collection consists of s
- `pensoft:bdj.12.e118010` [BINOMIAL] f 420 specimens covering all the eleven «Orthoptera families» occurring in Portugal. Specimens were c
- `pensoft:zookeys.1196.117947` [BINOMIAL] Agarwal I (2024) Two new species of the «Cnemaspis galaxia» complex (Squamata, Gekkonidae) from the
- `pensoft:mycokeys.110.134132` [BINOMIAL] -C (2024) Interesting mycoparasites and «Paradingleyomyces lepidopterorum» gen. et sp. nov. (Hypocreales, Polyceph
- `pensoft:bdj.14.e186195` [UNINOMIAL] «Antonina» Badalucco, Sabrina Lo Brutto, Jean-Clau
- `pensoft:zookeys.1279.188050` [BINOMIAL]  AV, Le MD, Ziegler T, Nguyen TQ (2026) «Sphenomorphus puhoatensis» (Squamata, Scincidae), a new skink from
- `pensoft:phytokeys.279.207098` [UNINOMIAL] ve recovered the genus as sister to the «Apocopis»–Germainia–Pogonatherum clade, supportin
- `pensoft:bdj.12.e134521` [UNINOMIAL] PCR) was conducted using TaKaRa Ex Taq («Takara» Bio, Shiga, Japan) with the universal p
- `pensoft:mycokeys.124.172775` [UNINOMIAL] ang W-Y, Wang X-C (2025) New species of «Aspergillus» in sections Cavernicolarum and Nigri fr
- `pensoft:bdj.14.e180342` [UNINOMIAL] and regionally (Kagiampaki et al. 2011, «Lazarina» et al. 2019, Panitsa et al. 2021).
- `pensoft:zookeys.1244.146861` [UNINOMIAL] storek P, Oboňa J (2025) Scuttle flies («Diptera», Phoridae) collected by mosquito trap f
- `pensoft:mycokeys.125.168474` [UNINOMIAL] 025) Unveiling species diversity within «Mortierellomycota» from China X: Three new species in Linn
- `pensoft:zookeys.1236.145914` [UNINOMIAL] al phylogenomics of pygmy grasshoppers («Orthoptera», Tetrigidae, Metrodorinae): description
- `pensoft:zookeys.1225.125030` [UNINOMIAL] ering behaviour of terrestrial isopods («Isopoda», Oniscidea): a field experiment. In: Tu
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
- `pensoft:zookeys.1232.142699` [UNINOMIAL] outhwestern Anatolia (mainly Burdur and «Isparta» provinces) in 2024. As a result of this
- `pensoft:zookeys.1258.168452` [ABBREVIATED] ov. is placed within a clade containing «M. euglenivorum» euglenivorum and species belonging to Q
- `pensoft:mycokeys.128.178090` [UNINOMIAL] across various locations in Sichuan and «Yunnan» Provinces. Morphological characteristic
- `pensoft:phytokeys.270.174879` [BINOMIAL] n Y, Yang H, Liu C, Song X, Ma S (2026) «Impatiens longcanggouensis» (Balsaminaceae): a new species from Sic
- `pensoft:bdj.12.e116039` [UNINOMIAL] h (Palombi 1926, Bush 1966, Bilio 1967, «Murina» 1981, Watzin 1983, Watzin 1985, Watzin 

## False negatives (30 of 2000 recorded)

- `pensoft:zookeys.1291.204651` [UNINOMIAL] «Doa» sp1
- `pensoft:bdj.14.e161845` [BINOMIAL] «Nutallochiton martiali»
- `pensoft:bdj.12.e118010` [UNINOMIAL] f 420 specimens covering all the eleven «Orthoptera» families occurring in Portugal. Specime
- `pensoft:zookeys.1196.117947` [UNINOMIAL] ia. Both new species are members of the «ornata» subclade within the beddomei clade. The
- `pensoft:mycokeys.110.134132` [UNINOMIAL] omyces lepidopterorum gen. et sp. nov. («Hypocreales», Polycephalomycetaceae) from Yunnan Pro
- `pensoft:bdj.14.e186195` [UNINOMIAL] he keywords “amphipod*”, “peracarid*”, “«crustacea»*”, “checklist" in combination with the 
- `pensoft:bdj.12.e134521` [UNINOMIAL] «Chiton» species belonging to the genus Ischnoch
- `pensoft:mycokeys.124.172775` [UNINOMIAL] site is the second member of the series «Hainanici» in section Cavernicolarum of subgenus N
- `pensoft:mycokeys.125.168474` [UNINOMIAL] , followed by Linnemannia with 24, then «Podia» and Entomortierella in equal third plac
- `pensoft:zookeys.1236.145914` [UNINOMIAL] tly, a new genus and two new species of «Metrodolrinae» from China are described and illustrate
- `pensoft:zookeys.1225.125030` [UNINOMIAL] h the 400 individuals of P. scaber. The «Armadillidium» colour group selection was carried out 
- `pensoft:zookeys.1268.173464` [UNINOMIAL] ision of the freshwater mussel subtribe «Cristariina» (Bivalvia, Unionidae) in China: descrip
- `pensoft:zookeys.1214.132950` [UNINOMIAL] ription of Peltidium nayarit (Copepoda, «Harpaticoida», Peltidiidae) and a new record at Revil
- `pensoft:mycokeys.123.160960` [ABBREVIATED] n addition, a comprehensive analysis of «D. eschscholtzii»’s worldwide host distribution revealed 
- `pensoft:mycokeys.133.187172` [UNINOMIAL]  genus Trichoderma Pers. (Hypocreaceae, «Hypocreales», Sordariomycetes, Ascomycota) is a wide
- `pensoft:mycokeys.107.122026` [UNINOMIAL] «Pestalotiopsis» fungi are widely distributed all over t
- `pensoft:zookeys.1275.178507` [UNINOMIAL]  Strand, 1928; Cnemaspis Strauch, 1887; «Cyrtodactylus (Geckoella)» Gray, 1827; Dravidogecko Smith, 1993; t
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
- `pensoft:zookeys.1216.128080` [UNINOMIAL] The «Polydesmida» is one of the most diverse orders of Di
- `pensoft:zookeys.1240.151021` [UNINOMIAL] wo new species of Nitocrella (Copepoda, «Harpacticoida») from a spring in Loei Province, northe
