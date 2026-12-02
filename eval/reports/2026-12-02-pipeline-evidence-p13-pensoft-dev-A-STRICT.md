# pipeline-evidence-p13 on pensoft / dev (mode A, match STRICT)

Date: 2026-12-02

Documents: 100

Finder: pipeline 0.1.0-SNAPSHOT, config `aa89f38b7b9a9177fbc2f2caccd93936b7f0993896657858edcad16af33dc4d5`, dictionary `316691`

- The JSON keeps the first 500 error samples of each kind: 500 of 1517 recorded false positives, 500 of 3116 false negatives. All counts are complete.

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 24000 | 1517 | 3116 | 0.941 | 0.885 | 0.912 |
| &nbsp;&nbsp;block:ABSTRACT | 889 | 10 | 32 | 0.989 | 0.965 | 0.977 |
| &nbsp;&nbsp;block:CAPTION | 2093 | 118 | 77 | 0.947 | 0.965 | 0.955 |
| &nbsp;&nbsp;block:FOOTNOTE | 66 | 4 | 3 | 0.943 | 0.957 | 0.950 |
| &nbsp;&nbsp;block:HEADING | 591 | 12 | 209 | 0.980 | 0.739 | 0.842 |
| &nbsp;&nbsp;block:PARAGRAPH | 13674 | 945 | 1071 | 0.935 | 0.927 | 0.931 |
| &nbsp;&nbsp;block:TABLE_CELL | 6447 | 421 | 1667 | 0.939 | 0.795 | 0.861 |
| &nbsp;&nbsp;block:TITLE | 240 | 7 | 57 | 0.972 | 0.808 | 0.882 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7703 | 49 | 123 | 0.994 | 0.984 | 0.989 |
| &nbsp;&nbsp;kind:BINOMIAL | 6933 | 610 | 63 | 0.919 | 0.991 | 0.954 |
| &nbsp;&nbsp;kind:INFRAGENERIC | 0 | 15 | 0 | 0.000 | 0.000 | 0.000 |
| &nbsp;&nbsp;kind:TRINOMIAL | 391 | 35 | 25 | 0.918 | 0.940 | 0.929 |
| &nbsp;&nbsp;kind:UNINOMIAL | 8973 | 808 | 2905 | 0.917 | 0.755 | 0.829 |
| &nbsp;&nbsp;lang:en | 18641 | 1035 | 2326 | 0.947 | 0.889 | 0.917 |
| &nbsp;&nbsp;lang:und | 5359 | 482 | 790 | 0.917 | 0.872 | 0.894 |
| acts | 155 | 153 | 10 | 0.503 | 0.939 | 0.655 |
| contexts | 190 | 451 | 1106 | 0.296 | 0.147 | 0.196 |
| main subject | 221 | 282 | 20 | 0.439 | 0.917 | 0.594 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 206

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 20600 | 21369 | 0.964 |
| &nbsp;&nbsp;kind:ABBREVIATED | 7024 | 7703 | 0.912 |
| &nbsp;&nbsp;kind:BINOMIAL | 6898 | 6903 | 0.999 |
| &nbsp;&nbsp;kind:TRINOMIAL | 388 | 391 | 0.992 |
| &nbsp;&nbsp;kind:UNINOMIAL | 6290 | 6372 | 0.987 |

## False positives (30 of 1517 recorded)

- `pensoft:mycokeys.128.172807` [BINOMIAL] six clades and one singleton within the «Hyphodermella core»; three of these correspond to species a
- `pensoft:mycokeys.104.117872` [BINOMIAL] , Al-Rejaie S, Tanaka K, Dai D-Q (2024) «Paramphibambusa bambusicola» gen. et. sp. nov., Arecophila xishuangb
- `pensoft:phytokeys.275.192014` [UNINOMIAL] arczyk et al. 2021a). Namely, clade III «Orobancheae» Lam. & DC. includes: Aphyllon Mitch., B
- `pensoft:zookeys.1251.145353` [UNINOMIAL]  (2025) A taxonomic review of the genus «Eversmannia» Staudinger, 1871 (Lepidoptera, Uraniida
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum». The morphology and multi-gene phylogen
- `pensoft:zookeys.1273.176856` [UNINOMIAL] R00259503) dissected on fifteen slides. «Paratypes» • 1♂ (MABIK CR00259504) dissected on te
- `pensoft:zookeys.1195.115889` [UNINOMIAL] (2024) Two new ant species of the genus «Leptogenys» (Hymenoptera, Formicidae) from Hainan, 
- `pensoft:zookeys.1217.125780` [UNINOMIAL] S (2024) Three new species of the genus «Bambusiphaga» Huang & Ding, 1979 (Hemiptera, Fulgoroi
- `pensoft:bdj.12.e130385` [UNINOMIAL] he FIS index for null allele frequency («FISIIM») using INEst (Chybicki and Burczyk 2008
- `pensoft:zookeys.1254.168429` [UNINOMIAL] inen A, Österman EM, Kaunisto KM (2025) «Amazoboea», a new genus of Darwin wasps (Hymenopte
- `pensoft:bdj.12.e132915` [INFRAGENERIC] pecimens and those present at UCDC from «Wamba (Kwilu)» collected by Heydon in 2006 and by Chap
- `pensoft:zookeys.1218.126535` [UNINOMIAL] omic Odyssey: An annotated checklist of «Peromyscus» (Cricetidae, Rodentia) in Honduras. Zoo
- `pensoft:phytokeys.247.131353` [UNINOMIAL] 24) Nomenclature and systematics of two «Cocconeis» species (Bacillariophyta) from Lake Bai
- `pensoft:phytokeys.263.163351` [INFRAGENERIC] rn Vietnam, with miscellaneous notes on «Dryopteris sect. Splendentes» (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL] ily: Sporidesmiaceae Summa veg. Scand., «Sectio» Post
- `pensoft:zookeys.1293.199475` [UNINOMIAL] -Q, Che Y-L (2026) Three new species of «Eucorydia» Hebard, 1929 (Blattodea, Corydioidea, C
- `pensoft:zookeys.1219.134970` [BINOMIAL] o K, Motomura H (2024) Redescription of «Parascorpaena moultoni» (Whitley, 1961) (Actinopterygii, Scorpa
- `pensoft:mycokeys.123.161540` [UNINOMIAL] Y, Niu Q-H, Hui F-L (2025) Phylogeny of «Phyllozyma» (Spiculogloeaceae, Spiculogloeales) wit
- `pensoft:zookeys.1232.141693` [UNINOMIAL] do BS, Guerrero RJ (2025) The ant genus «Nesomyrmex» Wheeler (Formicidae, Myrmicinae) from t
- `pensoft:mycokeys.126.174148` [UNINOMIAL] o N-N, Qiu N, Zhou M, Ma J (2025) Novel «Helicotubeufia» and Tubeufia (Tubeufiaceae, Tubeufiales
- `pensoft:zookeys.1257.165617` [UNINOMIAL] ed evidence reveals a new subspecies of «Amolops» Cope, 1865 (Anura, Ranidae) from northe
- `pensoft:bdj.12.e72511` [UNINOMIAL]  the neotropics is the Oropouche virus («Negarnaviricota», Bunyaviridae), whose main vector is Cu
- `pensoft:zookeys.1260.167263` [BINOMIAL] ary septa are longer and more numerous. «In vivo», the new species is distinguished by fu
- `pensoft:mycokeys.136.188385` [BINOMIAL] um likelihood bootstrap values ≥70% and «Bayesian posterior» probabilities ≥0.95, respectively. The 
- `pensoft:phytokeys.252.134081` [BINOMIAL] Ojha R, Rai S, Schneider H (2025) «Typhonium morangense» (Araceae), a new species from the tropi
- `pensoft:zookeys.1276.183701` [UNINOMIAL] ribed as entire in the literature, some «Singaporean» specimens exhibit a weakly concave base
- `pensoft:zookeys.1283.169111` [UNINOMIAL] ry, taxonomy and keys to the species of «Mysidae» (Crustacea, Mysida) from marine caves o
- `pensoft:bdj.12.e115464` [BINOMIAL] m, Sonchus daltonii, Tolpis farinulosa, «Umbilicus schmidtii»). Other mountainous regions, such as Pi
- `pensoft:mycokeys.127.173361` [BINOMIAL]  and morphology reveal two new species, «Ophiocordyceps ramosa» sp. nov. (Ophiocordycipitaceae) and Lep
- `pensoft:zookeys.1264.140174` [BINOMIAL] r N, Dulias K, Wang J, Schwalb A (2025) «Heterocypris exodonta» sp. nov. (Ostracoda, Cyprididae), morph

## False negatives (30 of 3116 recorded)

- `pensoft:mycokeys.128.172807` [UNINOMIAL] six clades and one singleton within the «Hyphodermella» core; three of these correspond to spec
- `pensoft:mycokeys.104.117872` [UNINOMIAL] azieri C. Moreau & E. Müll (Krug 1978). «Cainiaceae» is morphologically characterized by imm
- `pensoft:phytokeys.275.192014` [UNINOMIAL] «Orobanchaceae» is the largest parasitic plant family, 
- `pensoft:zookeys.1251.145353` [UNINOMIAL] ake and transferred it to the new genus «Eversmannia.» The distribution of Eversmannia is main
- `pensoft:mycokeys.113.140932` [ABBREVIATED] X. guttulata sp. nov. is clustered with «X. pruinosum.» The morphology and multi-gene phylogene
- `pensoft:zookeys.1273.176856` [UNINOMIAL] s of the family Canuellidae Lang, 1944 («Copepoda», Canuelloida) from the Western Pacific 
- `pensoft:zookeys.1217.125780` [UNINOMIAL]  genus Bambusiphaga Huang & Ding, 1979 («Hemiptera», Fulgoroidea, Delphacidae, Tropidocepha
- `pensoft:bdj.12.e130385` [ABBREVIATED] cular markers has hampered the study of «D. mun»’s genetic diversity and population stru
- `pensoft:zookeys.1254.168429` [UNINOMIAL] rwin wasps (Hymenoptera, Ichneumonidae, «Banchinae») from the Yasuní region, Ecuador: Amazo
- `pensoft:bdj.12.e132915` [UNINOMIAL]  the species diversity recorded so far. «Dolichoderinae» (2.7%, 20 species) is the next in the l
- `pensoft:zookeys.1218.126535` [UNINOMIAL] Deer «mice», Peromyscus, thrive in diverse environm
- `pensoft:phytokeys.247.131353` [UNINOMIAL] d systematics of two Cocconeis species («Bacillariophyta») from Lake Baikal: Cocconeis baicalensi
- `pensoft:phytokeys.263.163351` [UNINOMIAL] rn Vietnam, with miscellaneous notes on «Dryopteris» sect. Splendentes (Dryopteridaceae)
- `pensoft:mycokeys.141.209886` [UNINOMIAL] «Macadamia»-growing regions provide favorable habit
- `pensoft:zookeys.1293.199475` [UNINOMIAL] Although genetic divergence between the «zonata» population of E. dasytoides and E. qinl
- `pensoft:mycokeys.123.161540` [UNINOMIAL] «Spiculogloeales» was established by Bauer et al. (2006),
- `pensoft:zookeys.1232.141693` [UNINOMIAL] t genus Nesomyrmex Wheeler (Formicidae, «Myrmicinae») from the threatened Colombian tropical
- `pensoft:mycokeys.126.174148` [UNINOMIAL] Hainan Province, China. Thus, the genus «Helicotubeufia» now encapsulates four recognised specie
- `pensoft:zookeys.1257.165617` [UNINOMIAL] a new subspecies of Amolops Cope, 1865 («Anura», Ranidae) from northeastern Yunnan, Chi
- `pensoft:bdj.12.e72511` [UNINOMIAL] Culicoides Latreille («Diptera», Ceratopogonidae) of Colombia: records 
- `pensoft:zookeys.1260.167263` [UNINOMIAL] welling coral, Pavona giannii sp. nov. («Scleractinia», Agariciidae), with an overview of the 
- `pensoft:mycokeys.136.188385` [UNINOMIAL] «Fungi», encompassing mushrooms, molds, lichens
- `pensoft:phytokeys.252.134081` [UNINOMIAL] tribe Areae, belonging to the subfamily «Aroideae» (Zhao et al. 2023). The genus is widely
- `pensoft:zookeys.1276.183701` [UNINOMIAL] Annotated checklist of «Dermaptera» and Zoraptera (Insecta) of Singapore, w
- `pensoft:zookeys.1283.169111` [UNINOMIAL] omy and keys to the species of Mysidae («Crustacea», Mysida) from marine caves of the Carib
- `pensoft:bdj.12.e115464` [UNINOMIAL] «Araneae»
- `pensoft:mycokeys.127.173361` [UNINOMIAL] pecies, Ophiocordyceps ramosa sp. nov. («Ophiocordycipitaceae») and Leptobacillium hepiali sp. nov. (C
- `pensoft:zookeys.1264.140174` [UNINOMIAL] Heterocypris exodonta sp. nov. («Ostracoda», Cyprididae), morphological and molecul
- `pensoft:phytokeys.252.135155` [UNINOMIAL] Lilium, a genus in the tribe «Lilieae» of the family Liliaceae, comprises herb
- `pensoft:zookeys.1223.138220` [UNINOMIAL] «Sandracottus» Sharp, 1882
