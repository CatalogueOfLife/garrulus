# pipeline-base-final2 on live / test (mode A, match STRICT)

Date: 2026-12-06

Documents: 98

Finder: pipeline 0.1.0-SNAPSHOT, config `4b2f1b2aaa4bf9f3569f1f938b33fff967079643e8fac695348a5bc0b1adc01c`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 327 | 25 | 29 | 0.929 | 0.919 | 0.924 |
| &nbsp;&nbsp;block:ABSTRACT | 246 | 22 | 25 | 0.918 | 0.908 | 0.913 |
| &nbsp;&nbsp;block:TITLE | 81 | 3 | 4 | 0.964 | 0.953 | 0.959 |
| &nbsp;&nbsp;kind:ABBREVIATED | 53 | 0 | 1 | 1.000 | 0.981 | 0.991 |
| &nbsp;&nbsp;kind:BINOMIAL | 137 | 6 | 4 | 0.958 | 0.972 | 0.965 |
| &nbsp;&nbsp;kind:TRINOMIAL | 4 | 1 | 0 | 0.800 | 1.000 | 0.889 |
| &nbsp;&nbsp;kind:UNINOMIAL | 133 | 18 | 24 | 0.881 | 0.847 | 0.864 |
| &nbsp;&nbsp;lang:de | 57 | 7 | 2 | 0.891 | 0.966 | 0.927 |
| &nbsp;&nbsp;lang:en | 154 | 13 | 10 | 0.922 | 0.939 | 0.931 |
| &nbsp;&nbsp;lang:es | 32 | 2 | 0 | 0.941 | 1.000 | 0.970 |
| &nbsp;&nbsp;lang:fr | 34 | 1 | 4 | 0.971 | 0.895 | 0.932 |
| &nbsp;&nbsp;lang:pt | 20 | 2 | 1 | 0.909 | 0.952 | 0.930 |
| &nbsp;&nbsp;lang:ru | 15 | 0 | 2 | 1.000 | 0.882 | 0.938 |
| &nbsp;&nbsp;lang:zh | 15 | 0 | 10 | 1.000 | 0.600 | 0.750 |
| &nbsp;&nbsp;stratum:LIVE_EN | 154 | 13 | 10 | 0.922 | 0.939 | 0.931 |
| &nbsp;&nbsp;stratum:LIVE_NON_EN | 173 | 12 | 19 | 0.935 | 0.901 | 0.918 |
| acts | 7 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| contexts | 25 | 0 | 7 | 1.000 | 0.781 | 0.877 |
| main subject | 82 | 8 | 39 | 0.911 | 0.678 | 0.777 |
| authorship | 24 | 9 | 29 | 0.727 | 0.453 | 0.558 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 6

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 1 | 0.000 |
| &nbsp;&nbsp;kind:ABBREVIATED | 0 | 1 | 0.000 |

## False positives (25 of 25 recorded)

- `garrulus:119903` [UNINOMIAL] yta – Seligeriaceae) in den Ostalpen. – «Herzogia» 39: 178 –194. Die erweiterten Studien v
- `garrulus:76298` [UNINOMIAL] ied wood descriptions from west-central «Anatolia»: contribution to the composition of the
- `garrulus:91532` [BINOMIAL] e supraneurals; among fossil taxa, only «Dapalis shows» comparable variation in supraneural num
- `garrulus:129534` [UNINOMIAL] tory concentration (MIC) values against «Xoo» , Xac , and Rs were less than 50 μg mL 
- `garrulus:179699` [BINOMIAL] ned the composition of honeydew-feeding «Hymenoptera compared» to other environmental factors. Lycorma
- `garrulus:59543` [UNINOMIAL] heat Blast Pathogen (Magnaporthe oryzae «Triticum») by Loop-Mediated Isothermal Amplificat
- `garrulus:10898` [UNINOMIAL]  la colonización MA y el tipo anatómico «Arum». Se establece la funcionalidad de la si
- `garrulus:192770` [UNINOMIAL] asociados con su disminución bidecadal. «Ardeola», 73: 45-64.
- `garrulus:143791` [BINOMIAL] res. Le réseau SMAC (Surveillance de la «Mortalité anormale» des Chiroptères), animé par l’Office fr
- `garrulus:22375` [UNINOMIAL] . Martin (Dacrymycetaceae) para o bioma «Pampa», Brasil
- `garrulus:56671` [TRINOMIAL] idens machadoi pode ser diferenciada de «Genidens barbus pela»: margem lateral do esfenótico recortada
- `garrulus:119903` [UNINOMIAL] zahl bekannter Fundorte im bearbeiteten «Gebiet» auf insgesamt 22. Phänologie, der Leben
- `garrulus:76298` [UNINOMIAL] r knowledge on the forest structures of «Neogene» of Turkey. With this study, a total of 
- `garrulus:91532` [BINOMIAL] g of the evolutionary history of fossil «Ambassidae fishes». Katarina Bradić-Milinović. University 
- `garrulus:129534` [UNINOMIAL] terial activity, and the MIC values for «Xoo» and Rs were 6.25 μg mL −1 . The prelimi
- `garrulus:179699` [BINOMIAL]  biomass was the strongest predictor of «Hymenoptera community» composition, with temperature, landscap
- `garrulus:59543` [UNINOMIAL] blast, caused by the Magnaporthe oryzae «Triticum» pathotype, is an economically important
- `garrulus:119903` [UNINOMIAL] lich seiner Verbreitung und Ökologie im «Gebiet» diskutiert. Gefährdungsfaktoren der Sta
- `garrulus:59543` [BINOMIAL] at. Wheat blast symptoms are similar to «Fusarium head» scab and can cause confusion in the fie
- `garrulus:59543` [UNINOMIAL] n-field diagnostic exists for M. oryzae «Triticum». Loop-mediated isothermal amplification
- `garrulus:59543` [UNINOMIAL] be specific for M. oryzae and M. oryzae «Triticum», respectively. Specificity was determin
- `garrulus:59543` [UNINOMIAL] g 10-fold serial dilutions of M. oryzae «Triticum» gDNA. PoT2- and MoT3-based assays showe
- `garrulus:59543` [UNINOMIAL] specificity for M. oryzae and M. oryzae «Triticum», respectively, and sensitivity to appro
- `garrulus:59543` [UNINOMIAL]  and identified M. oryzae and M. oryzae «Triticum», respectively, using a field DNA extrac
- `garrulus:59543` [UNINOMIAL] esults show applicability for M. oryzae «Triticum» field surveillance, as well as identify

## False negatives (29 of 29 recorded)

- `garrulus:91532` [UNINOMIAL] e supraneurals; among fossil taxa, only «Dapalis» shows comparable variation in supraneur
- `garrulus:179699` [UNINOMIAL] ned the composition of honeydew-feeding «Hymenoptera» compared to other environmental factors
- `garrulus:3176` [UNINOMIAL]  Conexibacter, Nocardioides, Candidatus «Udaeobacter» and Gryllotalpicola. Exploratory paired
- `garrulus:46785` [UNINOMIAL] «Fungi» are major phytopathogens that have a st
- `garrulus:59543` [UNINOMIAL] at. Wheat blast symptoms are similar to «Fusarium» head scab and can cause confusion in th
- `garrulus:96095` [ABBREVIATED] s assessed in BALB/c mice infected with «L. major». Lesion size, splenic parasite burden (
- `garrulus:99675` [BINOMIAL] The role of bison («Bison bison») herbivory in the function of semi‐arid
- `garrulus:36117` [UNINOMIAL] Notes sur quelques espèces d’«Acanthocinini» nouveaux (Coleoptera, Cerambycidae, Lam
- `garrulus:86288` [UNINOMIAL] pèces de Cynorkis Thouars (Orchidaceae, «Orchidioideae», Habenariinae) des Mascareignes. Des co
- `garrulus:56671` [BINOMIAL] idens machadoi pode ser diferenciada de «Genidens barbus» pela: margem lateral do esfenótico reco
- `garrulus:25735` [BINOMIAL] ядков, 27 семейств, 36 родов. Два вида: «Conobolbitina dasypus»(Romagn.) T. Bau & H.B. Song и Leucopaxi
- `garrulus:84774` [UNINOMIAL] Aigeiros Duby) и бальзамических (секция «Tacamahaca» Spach) тополей – 13 таксонов, на втором
- `garrulus:127802` [UNINOMIAL] 异形入侵：越南和中国的两栖动物体内、外寄生蛭类 (环节动物门«Annelida»: 蛭纲Hirudinae）新纪录
- `garrulus:161306` [UNINOMIAL] rcoidites组合，时代为中始新世；3 708~3 784 m井段为海金沙孢«Lygodiumsporites»-杉粉Taxodiaceaepollenites-栎粉Quercoidites-
- `garrulus:91532` [UNINOMIAL] g of the evolutionary history of fossil «Ambassidae» fishes. Katarina Bradić-Milinović. Univ
- `garrulus:179699` [UNINOMIAL]  biomass was the strongest predictor of «Hymenoptera» community composition, with temperature
- `garrulus:46785` [UNINOMIAL]  we demonstrated the potentiality of <i>«Streptomyces»</i> sp. VNUA24 as a promising biocontro
- `garrulus:99675` [BINOMIAL] The American Plains Bison ( «Bison bison» ) is recognized as a grassland keystone
- `garrulus:36117` [UNINOMIAL] ., 2026. – Notes sur quelques espèces d’«Acanthocinini» nouveaux (Coleoptera, Cerambycidae, Lam
- `garrulus:127802` [UNINOMIAL] 入侵：越南和中国的两栖动物体内、外寄生蛭类 (环节动物门Annelida: 蛭纲«Hirudinae»）新纪录
- `garrulus:161306` [UNINOMIAL] ；3 708~3 784 m井段为海金沙孢Lygodiumsporites-杉粉«Taxodiaceaepollenites»-栎粉Quercoidites-桤木粉Alnipollenite组合，时代为晚始
- `garrulus:46785` [UNINOMIAL] t the strong antifungal potential of <i>«Streptomyces»</i> sp. VNUA24 and suggest that it is a
- `garrulus:36117` [UNINOMIAL] F6 Résumé. – Quatre nouvelles espèces d’«Acanthocinini» sont décrites de Guyane : Lepturges (Le
- `garrulus:161306` [UNINOMIAL] odiumsporites-杉粉Taxodiaceaepollenites-栎粉«Quercoidites»-桤木粉Alnipollenite组合，时代为晚始新世。根据生物地层研究结果，结
- `garrulus:161306` [UNINOMIAL] Taxodiaceaepollenites-栎粉Quercoidites-桤木粉«Alnipollenite»组合，时代为晚始新世。根据生物地层研究结果，结合B-7井岩石地层及与邻井对比结果
- `garrulus:161306` [UNINOMIAL] 7井自下而上可识别出2个孢粉组合, 其中3 852~4 200.4 m井段为杉粉«Taxodiaceaepollenites»-双束松粉Pinuspollenites-榆粉Ulmipollenite-栎粉Q
- `garrulus:161306` [UNINOMIAL] 4 200.4 m井段为杉粉Taxodiaceaepollenites-双束松粉«Pinuspollenites»-榆粉Ulmipollenite-栎粉Quercoidites组合，时代为中始新
- `garrulus:161306` [UNINOMIAL] diaceaepollenites-双束松粉Pinuspollenites-榆粉«Ulmipollenite»-栎粉Quercoidites组合，时代为中始新世；3 708~3 784 m井
- `garrulus:161306` [UNINOMIAL] s-双束松粉Pinuspollenites-榆粉Ulmipollenite-栎粉«Quercoidites»组合，时代为中始新世；3 708~3 784 m井段为海金沙孢Lygodiums
