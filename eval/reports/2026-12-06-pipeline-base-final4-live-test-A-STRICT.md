# pipeline-base-final4 on live / test (mode A, match STRICT)

Date: 2026-12-06

Documents: 98

Finder: pipeline 0.1.0-SNAPSHOT, config `8a4383ac592bb5e1eb2e7d48564ee6a0f96eb0485de3ea5bc19e9424d99bc20d`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 325 | 18 | 31 | 0.948 | 0.913 | 0.930 |
| &nbsp;&nbsp;block:ABSTRACT | 243 | 17 | 28 | 0.935 | 0.897 | 0.915 |
| &nbsp;&nbsp;block:TITLE | 82 | 1 | 3 | 0.988 | 0.965 | 0.976 |
| &nbsp;&nbsp;kind:ABBREVIATED | 53 | 0 | 1 | 1.000 | 0.981 | 0.991 |
| &nbsp;&nbsp;kind:BINOMIAL | 140 | 5 | 1 | 0.966 | 0.993 | 0.979 |
| &nbsp;&nbsp;kind:TRINOMIAL | 4 | 1 | 0 | 0.800 | 1.000 | 0.889 |
| &nbsp;&nbsp;kind:UNINOMIAL | 128 | 12 | 29 | 0.914 | 0.815 | 0.862 |
| &nbsp;&nbsp;lang:de | 55 | 2 | 4 | 0.965 | 0.932 | 0.948 |
| &nbsp;&nbsp;lang:en | 154 | 14 | 10 | 0.917 | 0.939 | 0.928 |
| &nbsp;&nbsp;lang:es | 32 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:fr | 35 | 0 | 3 | 1.000 | 0.921 | 0.959 |
| &nbsp;&nbsp;lang:pt | 18 | 1 | 3 | 0.947 | 0.857 | 0.900 |
| &nbsp;&nbsp;lang:ru | 16 | 1 | 1 | 0.941 | 0.941 | 0.941 |
| &nbsp;&nbsp;lang:zh | 15 | 0 | 10 | 1.000 | 0.600 | 0.750 |
| &nbsp;&nbsp;stratum:LIVE_EN | 154 | 14 | 10 | 0.917 | 0.939 | 0.928 |
| &nbsp;&nbsp;stratum:LIVE_NON_EN | 171 | 4 | 21 | 0.977 | 0.891 | 0.932 |
| acts | 7 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| contexts | 25 | 0 | 7 | 1.000 | 0.781 | 0.877 |
| main subject | 83 | 6 | 38 | 0.933 | 0.686 | 0.790 |
| authorship | 24 | 9 | 29 | 0.727 | 0.453 | 0.558 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 6

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 1 | 0.000 |
| &nbsp;&nbsp;kind:ABBREVIATED | 0 | 1 | 0.000 |

## False positives (18 of 18 recorded)

- `garrulus:91532` [BINOMIAL] e supraneurals; among fossil taxa, only «Dapalis shows» comparable variation in supraneural num
- `garrulus:129534` [UNINOMIAL] tory concentration (MIC) values against «Xoo» , Xac , and Rs were less than 50 μg mL 
- `garrulus:179699` [BINOMIAL] ned the composition of honeydew-feeding «Hymenoptera compared» to other environmental factors. Lycorma
- `garrulus:59543` [UNINOMIAL] heat Blast Pathogen (Magnaporthe oryzae «Triticum») by Loop-Mediated Isothermal Amplificat
- `garrulus:56671` [TRINOMIAL] idens machadoi pode ser diferenciada de «Genidens barbus pela»: margem lateral do esfenótico recortada
- `garrulus:214553` [UNINOMIAL] адаптивных гибридов огурцов Record F1 и «Fontina» F1 в качестве повторной культуре при ра
- `garrulus:91532` [BINOMIAL] g of the evolutionary history of fossil «Ambassidae fishes». Katarina Bradić-Milinović. University 
- `garrulus:129534` [UNINOMIAL] oncentration (MIC) values against Xoo , «Xac» , and Rs were less than 50 μg mL −1 . A
- `garrulus:179699` [BINOMIAL]  biomass was the strongest predictor of «Hymenoptera community» composition, with temperature, landscap
- `garrulus:59543` [UNINOMIAL] blast, caused by the Magnaporthe oryzae «Triticum» pathotype, is an economically important
- `garrulus:129534` [UNINOMIAL] terial activity, and the MIC values for «Xoo» and Rs were 6.25 μg mL −1 . The prelimi
- `garrulus:59543` [BINOMIAL] at. Wheat blast symptoms are similar to «Fusarium head» scab and can cause confusion in the fie
- `garrulus:59543` [UNINOMIAL] n-field diagnostic exists for M. oryzae «Triticum». Loop-mediated isothermal amplification
- `garrulus:59543` [UNINOMIAL] be specific for M. oryzae and M. oryzae «Triticum», respectively. Specificity was determin
- `garrulus:59543` [UNINOMIAL] g 10-fold serial dilutions of M. oryzae «Triticum» gDNA. PoT2- and MoT3-based assays showe
- `garrulus:59543` [UNINOMIAL] specificity for M. oryzae and M. oryzae «Triticum», respectively, and sensitivity to appro
- `garrulus:59543` [UNINOMIAL]  and identified M. oryzae and M. oryzae «Triticum», respectively, using a field DNA extrac
- `garrulus:59543` [UNINOMIAL] esults show applicability for M. oryzae «Triticum» field surveillance, as well as identify

## False negatives (30 of 31 recorded)

- `garrulus:76298` [UNINOMIAL]  samples as Glyptostroboxylon Conwentz, «Sequoioxylon» Torrey, Pinuxylon Gothan and Quercoxylo
- `garrulus:91532` [UNINOMIAL] e supraneurals; among fossil taxa, only «Dapalis» shows comparable variation in supraneur
- `garrulus:179699` [UNINOMIAL] ned the composition of honeydew-feeding «Hymenoptera» compared to other environmental factors
- `garrulus:3176` [UNINOMIAL] ssociated lineages including Treponema, «Tyzzerella» and Candidatus Symbiothrix, whereas int
- `garrulus:46785` [UNINOMIAL] «Fungi» are major phytopathogens that have a st
- `garrulus:59543` [UNINOMIAL] at. Wheat blast symptoms are similar to «Fusarium» head scab and can cause confusion in th
- `garrulus:96095` [ABBREVIATED] s assessed in BALB/c mice infected with «L. major». Lesion size, splenic parasite burden (
- `garrulus:36117` [UNINOMIAL] Notes sur quelques espèces d’«Acanthocinini» nouveaux (Coleoptera, Cerambycidae, Lam
- `garrulus:56671` [BINOMIAL] idens machadoi pode ser diferenciada de «Genidens barbus» pela: margem lateral do esfenótico reco
- `garrulus:78879` [UNINOMIAL] is, incluindo espécimes-tipo. No Ceará, «Solanum» está representado por 31 espécies, das 
- `garrulus:84774` [UNINOMIAL] Aigeiros Duby) и бальзамических (секция «Tacamahaca» Spach) тополей – 13 таксонов, на втором
- `garrulus:127802` [UNINOMIAL] 异形入侵：越南和中国的两栖动物体内、外寄生蛭类 (环节动物门«Annelida»: 蛭纲Hirudinae）新纪录
- `garrulus:161306` [UNINOMIAL] rcoidites组合，时代为中始新世；3 708~3 784 m井段为海金沙孢«Lygodiumsporites»-杉粉Taxodiaceaepollenites-栎粉Quercoidites-
- `garrulus:76298` [UNINOMIAL] iocene in Çukurköy. Results showed that «Sequoioxylon» and evergreen oaks lived in early Mioce
- `garrulus:91532` [UNINOMIAL] g of the evolutionary history of fossil «Ambassidae» fishes. Katarina Bradić-Milinović. Univ
- `garrulus:179699` [UNINOMIAL]  biomass was the strongest predictor of «Hymenoptera» community composition, with temperature
- `garrulus:3176` [UNINOMIAL] ng Treponema, Tyzzerella and Candidatus «Symbiothrix», whereas internal nest walls showed gre
- `garrulus:46785` [UNINOMIAL]  we demonstrated the potentiality of <i>«Streptomyces»</i> sp. VNUA24 as a promising biocontro
- `garrulus:36117` [UNINOMIAL] ., 2026. – Notes sur quelques espèces d’«Acanthocinini» nouveaux (Coleoptera, Cerambycidae, Lam
- `garrulus:78879` [UNINOMIAL] do o levantamento dos representantes de «Solanum» (Solanaceae) como parte do projeto “Flo
- `garrulus:127802` [UNINOMIAL] 入侵：越南和中国的两栖动物体内、外寄生蛭类 (环节动物门Annelida: 蛭纲«Hirudinae»）新纪录
- `garrulus:161306` [UNINOMIAL] ；3 708~3 784 m井段为海金沙孢Lygodiumsporites-杉粉«Taxodiaceaepollenites»-栎粉Quercoidites-桤木粉Alnipollenite组合，时代为晚始
- `garrulus:3176` [UNINOMIAL]  Conexibacter, Nocardioides, Candidatus «Udaeobacter» and Gryllotalpicola. Exploratory paired
- `garrulus:46785` [UNINOMIAL] t the strong antifungal potential of <i>«Streptomyces»</i> sp. VNUA24 and suggest that it is a
- `garrulus:36117` [UNINOMIAL] F6 Résumé. – Quatre nouvelles espèces d’«Acanthocinini» sont décrites de Guyane : Lepturges (Le
- `garrulus:161306` [UNINOMIAL] odiumsporites-杉粉Taxodiaceaepollenites-栎粉«Quercoidites»-桤木粉Alnipollenite组合，时代为晚始新世。根据生物地层研究结果，结
- `garrulus:161306` [UNINOMIAL] Taxodiaceaepollenites-栎粉Quercoidites-桤木粉«Alnipollenite»组合，时代为晚始新世。根据生物地层研究结果，结合B-7井岩石地层及与邻井对比结果
- `garrulus:161306` [UNINOMIAL] 7井自下而上可识别出2个孢粉组合, 其中3 852~4 200.4 m井段为杉粉«Taxodiaceaepollenites»-双束松粉Pinuspollenites-榆粉Ulmipollenite-栎粉Q
- `garrulus:161306` [UNINOMIAL] 4 200.4 m井段为杉粉Taxodiaceaepollenites-双束松粉«Pinuspollenites»-榆粉Ulmipollenite-栎粉Quercoidites组合，时代为中始新
- `garrulus:161306` [UNINOMIAL] diaceaepollenites-双束松粉Pinuspollenites-榆粉«Ulmipollenite»-栎粉Quercoidites组合，时代为中始新世；3 708~3 784 m井
