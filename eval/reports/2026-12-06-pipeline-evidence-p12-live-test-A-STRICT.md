# pipeline-evidence-p12 on live / test (mode A, match STRICT)

Date: 2026-12-06

Documents: 98

Finder: pipeline 0.1.0-SNAPSHOT, config `009881e9fa56bbc0207cc6fbc8330deba17ed90542b2761440d64d5a6deeb849`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 326 | 23 | 30 | 0.934 | 0.916 | 0.925 |
| &nbsp;&nbsp;block:ABSTRACT | 247 | 21 | 24 | 0.922 | 0.911 | 0.917 |
| &nbsp;&nbsp;block:TITLE | 79 | 2 | 6 | 0.975 | 0.929 | 0.952 |
| &nbsp;&nbsp;kind:ABBREVIATED | 53 | 0 | 1 | 1.000 | 0.981 | 0.991 |
| &nbsp;&nbsp;kind:BINOMIAL | 135 | 2 | 6 | 0.985 | 0.957 | 0.971 |
| &nbsp;&nbsp;kind:TRINOMIAL | 4 | 1 | 0 | 0.800 | 1.000 | 0.889 |
| &nbsp;&nbsp;kind:UNINOMIAL | 134 | 20 | 23 | 0.870 | 0.854 | 0.862 |
| &nbsp;&nbsp;lang:de | 54 | 3 | 5 | 0.947 | 0.915 | 0.931 |
| &nbsp;&nbsp;lang:en | 154 | 10 | 10 | 0.939 | 0.939 | 0.939 |
| &nbsp;&nbsp;lang:es | 32 | 1 | 0 | 0.970 | 1.000 | 0.985 |
| &nbsp;&nbsp;lang:fr | 35 | 0 | 3 | 1.000 | 0.921 | 0.959 |
| &nbsp;&nbsp;lang:pt | 20 | 5 | 1 | 0.800 | 0.952 | 0.870 |
| &nbsp;&nbsp;lang:ru | 17 | 2 | 0 | 0.895 | 1.000 | 0.944 |
| &nbsp;&nbsp;lang:zh | 14 | 2 | 11 | 0.875 | 0.560 | 0.683 |
| &nbsp;&nbsp;stratum:LIVE_EN | 154 | 10 | 10 | 0.939 | 0.939 | 0.939 |
| &nbsp;&nbsp;stratum:LIVE_NON_EN | 172 | 13 | 20 | 0.930 | 0.896 | 0.912 |
| acts | 7 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| contexts | 25 | 0 | 7 | 1.000 | 0.781 | 0.877 |
| main subject | 81 | 6 | 40 | 0.931 | 0.669 | 0.779 |
| authorship | 24 | 8 | 29 | 0.750 | 0.453 | 0.565 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 1

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 1 | 0.000 |
| &nbsp;&nbsp;kind:ABBREVIATED | 0 | 1 | 0.000 |

## False positives (23 of 23 recorded)

- `garrulus:119903` [UNINOMIAL] yta – Seligeriaceae) in den Ostalpen. – «Herzogia» 39: 178 –194. Die erweiterten Studien v
- `garrulus:76298` [UNINOMIAL] r knowledge on the forest structures of «Neogene» of Turkey. With this study, a total of 
- `garrulus:91532` [UNINOMIAL] elgrade, Faculty of Mining and Geology, «Đušina» 7, 11000 Belgrade, Serbia (correspondin
- `garrulus:129534` [UNINOMIAL] tory concentration (MIC) values against «Xoo» , Xac , and Rs were less than 50 μg mL 
- `garrulus:59543` [UNINOMIAL] heat Blast Pathogen (Magnaporthe oryzae «Triticum») by Loop-Mediated Isothermal Amplificat
- `garrulus:10898` [UNINOMIAL]  la colonización MA y el tipo anatómico «Arum». Se establece la funcionalidad de la si
- `garrulus:22375` [UNINOMIAL] . Martin (Dacrymycetaceae) para o bioma «Pampa», Brasil
- `garrulus:56671` [TRINOMIAL] idens machadoi pode ser diferenciada de «Genidens barbus pela»: margem lateral do esfenótico recortada
- `garrulus:208645` [UNINOMIAL] esearch Institute of Agriculture of the «Ufa» Federal Research Center of the Russian 
- `garrulus:214553` [UNINOMIAL] адаптивных гибридов огурцов Record F1 и «Fontina» F1 в качестве повторной культуре при ра
- `garrulus:127802` [UNINOMIAL] nteractions remain poorly documented in «Indochina». This study provides the first document
- `garrulus:129534` [UNINOMIAL] terial activity, and the MIC values for «Xoo» and Rs were 6.25 μg mL −1 . The prelimi
- `garrulus:59543` [BINOMIAL] blast, caused by the Magnaporthe oryzae «Triticum pathotype», is an economically important fungal di
- `garrulus:22375` [UNINOMIAL] O bioma «Pampa», embora abrigue cerca de 9% da biodiver
- `garrulus:127802` [UNINOMIAL] edge of leech–amphibian interactions in «Indochina», highlight a previously unrecognized li
- `garrulus:59543` [UNINOMIAL] n-field diagnostic exists for M. oryzae «Triticum». Loop-mediated isothermal amplification
- `garrulus:22375` [UNINOMIAL] tro de Dacryopinax elegans para o bioma «Pampa», no estado do Rio Grande do Sul. Embora
- `garrulus:59543` [UNINOMIAL] be specific for M. oryzae and M. oryzae «Triticum», respectively. Specificity was determin
- `garrulus:22375` [BINOMIAL] icos em remanescentes de mata nativa do «Pampa reforça» a necessidade urgente de estudos sistem
- `garrulus:59543` [UNINOMIAL] g 10-fold serial dilutions of M. oryzae «Triticum» gDNA. PoT2- and MoT3-based assays showe
- `garrulus:59543` [UNINOMIAL] specificity for M. oryzae and M. oryzae «Triticum», respectively, and sensitivity to appro
- `garrulus:59543` [UNINOMIAL]  and identified M. oryzae and M. oryzae «Triticum», respectively, using a field DNA extrac
- `garrulus:59543` [UNINOMIAL] esults show applicability for M. oryzae «Triticum» field surveillance, as well as identify

## False negatives (30 of 30 recorded)

- `garrulus:143788` [UNINOMIAL] enkernkäfer (Coleoptera: Curculionidae: «Platypodinae»)
- `garrulus:76298` [UNINOMIAL]  samples as Glyptostroboxylon Conwentz, «Sequoioxylon» Torrey, Pinuxylon Gothan and Quercoxylo
- `garrulus:179699` [UNINOMIAL] hoptera (0.38%), Opiliones (0.38%), and «Stylommatophora» (0.06%). Among Hymenoptera, we identifi
- `garrulus:3176` [UNINOMIAL] ssociated lineages including Treponema, «Tyzzerella» and Candidatus Symbiothrix, whereas int
- `garrulus:46785` [UNINOMIAL] «Fungi» are major phytopathogens that have a st
- `garrulus:96095` [BINOMIAL]  of amphotericin B emulsion gel against «Leishmania major» in a murine model: parasite burden, gen
- `garrulus:99675` [BINOMIAL] The role of bison («Bison bison») herbivory in the function of semi‐arid
- `garrulus:36117` [UNINOMIAL] Notes sur quelques espèces d’«Acanthocinini» nouveaux (Coleoptera, Cerambycidae, Lam
- `garrulus:56671` [BINOMIAL] idens machadoi pode ser diferenciada de «Genidens barbus» pela: margem lateral do esfenótico reco
- `garrulus:127802` [UNINOMIAL] 异形入侵：越南和中国的两栖动物体内、外寄生蛭类 (环节动物门«Annelida»: 蛭纲Hirudinae）新纪录
- `garrulus:161306` [UNINOMIAL] rcoidites组合，时代为中始新世；3 708~3 784 m井段为海金沙孢«Lygodiumsporites»-杉粉Taxodiaceaepollenites-栎粉Quercoidites-
- `garrulus:43534` [BINOMIAL] ptanthus mongolicus, Lycium ruthenicum, «Xanthoceras sorbifolium», and Tamarix ramosissima using the dilu
- `garrulus:76298` [UNINOMIAL] quoioxylon Torrey, Pinuxylon Gothan and «Quercoxylon» Kräusel. The geological setting is from
- `garrulus:3176` [UNINOMIAL] ng Treponema, Tyzzerella and Candidatus «Symbiothrix», whereas internal nest walls showed gre
- `garrulus:96095` [BINOMIAL]  (AmB-NEG) for the topical treatment of «Leishmania major» infection in mice. AmB was incorporated
- `garrulus:99675` [BINOMIAL] The American Plains Bison ( «Bison bison» ) is recognized as a grassland keystone
- `garrulus:36117` [UNINOMIAL] ., 2026. – Notes sur quelques espèces d’«Acanthocinini» nouveaux (Coleoptera, Cerambycidae, Lam
- `garrulus:127802` [UNINOMIAL] 入侵：越南和中国的两栖动物体内、外寄生蛭类 (环节动物门Annelida: 蛭纲«Hirudinae»）新纪录
- `garrulus:161306` [UNINOMIAL] ；3 708~3 784 m井段为海金沙孢Lygodiumsporites-杉粉«Taxodiaceaepollenites»-栎粉Quercoidites-桤木粉Alnipollenite组合，时代为晚始
- `garrulus:76298` [UNINOMIAL] iocene in Çukurköy. Results showed that «Sequoioxylon» and evergreen oaks lived in early Mioce
- `garrulus:3176` [UNINOMIAL]  Conexibacter, Nocardioides, Candidatus «Udaeobacter» and Gryllotalpicola. Exploratory paired
- `garrulus:96095` [ABBREVIATED] s assessed in BALB/c mice infected with «L. major». Lesion size, splenic parasite burden (
- `garrulus:36117` [UNINOMIAL] F6 Résumé. – Quatre nouvelles espèces d’«Acanthocinini» sont décrites de Guyane : Lepturges (Le
- `garrulus:161306` [UNINOMIAL] odiumsporites-杉粉Taxodiaceaepollenites-栎粉«Quercoidites»-桤木粉Alnipollenite组合，时代为晚始新世。根据生物地层研究结果，结
- `garrulus:76298` [UNINOMIAL]  region, and that during middle Miocene «Glyptostroboxylon» was the main element of the swamp fores
- `garrulus:161306` [UNINOMIAL] Taxodiaceaepollenites-栎粉Quercoidites-桤木粉«Alnipollenite»组合，时代为晚始新世。根据生物地层研究结果，结合B-7井岩石地层及与邻井对比结果
- `garrulus:161306` [UNINOMIAL] 7井自下而上可识别出2个孢粉组合, 其中3 852~4 200.4 m井段为杉粉«Taxodiaceaepollenites»-双束松粉Pinuspollenites-榆粉Ulmipollenite-栎粉Q
- `garrulus:161306` [UNINOMIAL] 4 200.4 m井段为杉粉Taxodiaceaepollenites-双束松粉«Pinuspollenites»-榆粉Ulmipollenite-栎粉Quercoidites组合，时代为中始新
- `garrulus:161306` [UNINOMIAL] diaceaepollenites-双束松粉Pinuspollenites-榆粉«Ulmipollenite»-栎粉Quercoidites组合，时代为中始新世；3 708~3 784 m井
- `garrulus:161306` [UNINOMIAL] s-双束松粉Pinuspollenites-榆粉Ulmipollenite-栎粉«Quercoidites»组合，时代为中始新世；3 708~3 784 m井段为海金沙孢Lygodiums
