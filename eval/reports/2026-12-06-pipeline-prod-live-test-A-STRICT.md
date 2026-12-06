# remote:http://localhost:18096-prod on live / test (mode A, match STRICT)

Date: 2026-12-06

Documents: 98

Finder: pipeline 0.1.0-SNAPSHOT, config `5af6db8ca514bbf0581f1e77a241a66cb2bca27f2c3b550bc6e7b1deba92297c`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 321 | 17 | 35 | 0.950 | 0.902 | 0.925 |
| &nbsp;&nbsp;block:ABSTRACT | 241 | 16 | 30 | 0.938 | 0.889 | 0.913 |
| &nbsp;&nbsp;block:TITLE | 80 | 1 | 5 | 0.988 | 0.941 | 0.964 |
| &nbsp;&nbsp;kind:ABBREVIATED | 52 | 1 | 2 | 0.981 | 0.963 | 0.972 |
| &nbsp;&nbsp;kind:BINOMIAL | 138 | 5 | 3 | 0.965 | 0.979 | 0.972 |
| &nbsp;&nbsp;kind:TRINOMIAL | 4 | 1 | 0 | 0.800 | 1.000 | 0.889 |
| &nbsp;&nbsp;kind:UNINOMIAL | 127 | 10 | 30 | 0.927 | 0.809 | 0.864 |
| &nbsp;&nbsp;lang:de | 54 | 3 | 5 | 0.947 | 0.915 | 0.931 |
| &nbsp;&nbsp;lang:en | 154 | 12 | 10 | 0.928 | 0.939 | 0.933 |
| &nbsp;&nbsp;lang:es | 32 | 1 | 0 | 0.970 | 1.000 | 0.985 |
| &nbsp;&nbsp;lang:fr | 33 | 0 | 5 | 1.000 | 0.868 | 0.930 |
| &nbsp;&nbsp;lang:pt | 18 | 1 | 3 | 0.947 | 0.857 | 0.900 |
| &nbsp;&nbsp;lang:ru | 15 | 0 | 2 | 1.000 | 0.882 | 0.938 |
| &nbsp;&nbsp;lang:zh | 15 | 0 | 10 | 1.000 | 0.600 | 0.750 |
| &nbsp;&nbsp;stratum:LIVE_EN | 154 | 12 | 10 | 0.928 | 0.939 | 0.933 |
| &nbsp;&nbsp;stratum:LIVE_NON_EN | 167 | 5 | 25 | 0.971 | 0.870 | 0.918 |
| acts | 7 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| contexts | 25 | 0 | 7 | 1.000 | 0.781 | 0.877 |
| main subject | 82 | 5 | 39 | 0.943 | 0.678 | 0.788 |
| authorship | 24 | 8 | 28 | 0.750 | 0.462 | 0.571 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 7

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (17 of 17 recorded)

- `garrulus:119903` [ABBREVIATED] llweise präsente infraspezifische Taxon «S. trifaria» (Brid.) Lindb. var. longifolia (Brid.) 
- `garrulus:91532` [BINOMIAL] e supraneurals; among fossil taxa, only «Dapalis shows» comparable variation in supraneural num
- `garrulus:179699` [BINOMIAL] ned the composition of honeydew-feeding «Hymenoptera compared» to other environmental factors. Lycorma
- `garrulus:59543` [UNINOMIAL] heat Blast Pathogen (Magnaporthe oryzae «Triticum») by Loop-Mediated Isothermal Amplificat
- `garrulus:96868` [UNINOMIAL] , sampled from Andhra Pradesh, Gujarat, «Odisha», and West Bengal. The results revealed 
- `garrulus:192770` [UNINOMIAL] asociados con su disminución bidecadal. «Ardeola», 73: 45-64.
- `garrulus:56671` [TRINOMIAL] idens machadoi pode ser diferenciada de «Genidens barbus pela»: margem lateral do esfenótico recortada
- `garrulus:91532` [BINOMIAL] g of the evolutionary history of fossil «Ambassidae fishes». Katarina Bradić-Milinović. University 
- `garrulus:179699` [BINOMIAL]  biomass was the strongest predictor of «Hymenoptera community» composition, with temperature, landscap
- `garrulus:59543` [UNINOMIAL] blast, caused by the Magnaporthe oryzae «Triticum» pathotype, is an economically important
- `garrulus:59543` [BINOMIAL] at. Wheat blast symptoms are similar to «Fusarium head» scab and can cause confusion in the fie
- `garrulus:59543` [UNINOMIAL] n-field diagnostic exists for M. oryzae «Triticum». Loop-mediated isothermal amplification
- `garrulus:59543` [UNINOMIAL] be specific for M. oryzae and M. oryzae «Triticum», respectively. Specificity was determin
- `garrulus:59543` [UNINOMIAL] g 10-fold serial dilutions of M. oryzae «Triticum» gDNA. PoT2- and MoT3-based assays showe
- `garrulus:59543` [UNINOMIAL] specificity for M. oryzae and M. oryzae «Triticum», respectively, and sensitivity to appro
- `garrulus:59543` [UNINOMIAL]  and identified M. oryzae and M. oryzae «Triticum», respectively, using a field DNA extrac
- `garrulus:59543` [UNINOMIAL] esults show applicability for M. oryzae «Triticum» field surveillance, as well as identify

## False negatives (30 of 35 recorded)

- `garrulus:119903` [ABBREVIATED] llweise präsente infraspezifische Taxon «S. trifaria (Brid.) Lindb. var. longifolia» (Brid.) Ochyra & Gos hinsichtlich seine
- `garrulus:161137` [UNINOMIAL] sowohl die taxonomische Komplexität von «Furcraea» als auch die zunehmende Präsenz nicht h
- `garrulus:91532` [UNINOMIAL] e supraneurals; among fossil taxa, only «Dapalis» shows comparable variation in supraneur
- `garrulus:179699` [UNINOMIAL] ned the composition of honeydew-feeding «Hymenoptera» compared to other environmental factors
- `garrulus:3176` [UNINOMIAL] y termite-associated lineages including «Treponema», Tyzzerella and Candidatus Symbiothrix,
- `garrulus:46785` [UNINOMIAL] «Fungi» are major phytopathogens that have a st
- `garrulus:59543` [UNINOMIAL] at. Wheat blast symptoms are similar to «Fusarium» head scab and can cause confusion in th
- `garrulus:96095` [ABBREVIATED] s assessed in BALB/c mice infected with «L. major». Lesion size, splenic parasite burden (
- `garrulus:99675` [BINOMIAL] The role of bison («Bison bison») herbivory in the function of semi‐arid
- `garrulus:36117` [UNINOMIAL] Notes sur quelques espèces d’«Acanthocinini» nouveaux (Coleoptera, Cerambycidae, Lam
- `garrulus:86288` [UNINOMIAL] ecies of Cynorkis Thouars (Orchidaceae, «Orchidioideae», Habenariinae) from the Mascarene Islan
- `garrulus:56671` [BINOMIAL] idens machadoi pode ser diferenciada de «Genidens barbus» pela: margem lateral do esfenótico reco
- `garrulus:78879` [UNINOMIAL] is, incluindo espécimes-tipo. No Ceará, «Solanum» está representado por 31 espécies, das 
- `garrulus:25735` [BINOMIAL] ядков, 27 семейств, 36 родов. Два вида: «Conobolbitina dasypus»(Romagn.) T. Bau & H.B. Song и Leucopaxi
- `garrulus:84774` [UNINOMIAL] Aigeiros Duby) и бальзамических (секция «Tacamahaca» Spach) тополей – 13 таксонов, на втором
- `garrulus:127802` [UNINOMIAL] 异形入侵：越南和中国的两栖动物体内、外寄生蛭类 (环节动物门«Annelida»: 蛭纲Hirudinae）新纪录
- `garrulus:161306` [UNINOMIAL] rcoidites组合，时代为中始新世；3 708~3 784 m井段为海金沙孢«Lygodiumsporites»-杉粉Taxodiaceaepollenites-栎粉Quercoidites-
- `garrulus:91532` [UNINOMIAL] g of the evolutionary history of fossil «Ambassidae» fishes. Katarina Bradić-Milinović. Univ
- `garrulus:179699` [UNINOMIAL]  biomass was the strongest predictor of «Hymenoptera» community composition, with temperature
- `garrulus:3176` [UNINOMIAL]  Conexibacter, Nocardioides, Candidatus «Udaeobacter» and Gryllotalpicola. Exploratory paired
- `garrulus:46785` [UNINOMIAL]  we demonstrated the potentiality of <i>«Streptomyces»</i> sp. VNUA24 as a promising biocontro
- `garrulus:36117` [UNINOMIAL] ., 2026. – Notes sur quelques espèces d’«Acanthocinini» nouveaux (Coleoptera, Cerambycidae, Lam
- `garrulus:86288` [UNINOMIAL] pèces de Cynorkis Thouars (Orchidaceae, «Orchidioideae», Habenariinae) des Mascareignes. Des co
- `garrulus:78879` [UNINOMIAL] do o levantamento dos representantes de «Solanum» (Solanaceae) como parte do projeto “Flo
- `garrulus:127802` [UNINOMIAL] 入侵：越南和中国的两栖动物体内、外寄生蛭类 (环节动物门Annelida: 蛭纲«Hirudinae»）新纪录
- `garrulus:161306` [UNINOMIAL] ；3 708~3 784 m井段为海金沙孢Lygodiumsporites-杉粉«Taxodiaceaepollenites»-栎粉Quercoidites-桤木粉Alnipollenite组合，时代为晚始
- `garrulus:91532` [UNINOMIAL] c and describe a new genus and species, «Neodapalis» haraldahnelti n. gen. et n. sp. The typ
- `garrulus:46785` [UNINOMIAL] t the strong antifungal potential of <i>«Streptomyces»</i> sp. VNUA24 and suggest that it is a
- `garrulus:36117` [UNINOMIAL] F6 Résumé. – Quatre nouvelles espèces d’«Acanthocinini» sont décrites de Guyane : Lepturges (Le
- `garrulus:161306` [UNINOMIAL] odiumsporites-杉粉Taxodiaceaepollenites-栎粉«Quercoidites»-桤木粉Alnipollenite组合，时代为晚始新世。根据生物地层研究结果，结
