# pipeline-evidence-p13 on curated / dev (mode A, match STRICT)

Date: 2026-12-02

Documents: 29

Finder: pipeline 0.1.0-SNAPSHOT, config `aa89f38b7b9a9177fbc2f2caccd93936b7f0993896657858edcad16af33dc4d5`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 197 | 5 | 8 | 0.975 | 0.961 | 0.968 |
| &nbsp;&nbsp;block:ABSTRACT | 51 | 2 | 4 | 0.962 | 0.927 | 0.944 |
| &nbsp;&nbsp;block:CAPTION | 31 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:HEADING | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 95 | 1 | 2 | 0.990 | 0.979 | 0.984 |
| &nbsp;&nbsp;block:TABLE_CELL | 2 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 9 | 2 | 2 | 0.818 | 0.818 | 0.818 |
| &nbsp;&nbsp;kind:ABBREVIATED | 74 | 1 | 1 | 0.987 | 0.987 | 0.987 |
| &nbsp;&nbsp;kind:BINOMIAL | 76 | 1 | 4 | 0.987 | 0.950 | 0.968 |
| &nbsp;&nbsp;kind:UNINOMIAL | 47 | 3 | 3 | 0.940 | 0.940 | 0.940 |
| &nbsp;&nbsp;lang:en | 139 | 5 | 7 | 0.965 | 0.952 | 0.959 |
| &nbsp;&nbsp;lang:es | 3 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:fr | 19 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 36 | 0 | 1 | 1.000 | 0.973 | 0.986 |
| &nbsp;&nbsp;stratum:ACTS | 5 | 3 | 1 | 0.625 | 0.833 | 0.714 |
| &nbsp;&nbsp;stratum:BROAD_EN | 33 | 1 | 5 | 0.971 | 0.868 | 0.917 |
| &nbsp;&nbsp;stratum:NON_EN | 22 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:PENSOFT | 137 | 1 | 2 | 0.993 | 0.986 | 0.989 |
| acts | 6 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| contexts | 2 | 8 | 0 | 0.200 | 1.000 | 0.333 |
| main subject | 4 | 12 | 5 | 0.250 | 0.444 | 0.320 |
| authorship | 16 | 6 | 9 | 0.727 | 0.640 | 0.681 |

Gold names inside a longer candidate, accepted or rejected (absorbed): 0

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (5 of 5 recorded)

- `openalex:W7114795836` [ABBREVIATED] probiotic candidates L. acidophilus and «L. delbrueckii» spp. bulgaricus, along with assessments
- `pensoft:zookeys.1243.152263` [BINOMIAL] ng, Dasi; 16 Aug. 2016; NCHUZOOL 16034. «Ptychognathus lipkei» NK Ng, 2010: Philippines • 4 males (par
- `openalex:W4405013555` [UNINOMIAL] angensis, a new species of the subgenus «Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `openalex:W4405013555` [UNINOMIAL] d of the genus Culex Linnaeus (Diptera: «Culicidae») from Bhutan
- `openalex:W4405013555` [UNINOMIAL] sp. nov. The species is a member of the «Fragilis» Group. The fourth-instar larva is descr

## False negatives (8 of 8 recorded)

- `openalex:W7114795836` [ABBREVIATED] probiotic candidates L. acidophilus and «L. delbrueckii spp. bulgaricus», along with assessments of the prebioti
- `openalex:W4414865928` [UNINOMIAL] the WHO-IWGE (Informal Working Group on «Echinococcosis») CE1-CE3 hydatid cysts. Differentials i
- `openalex:W4408298287` [UNINOMIAL] ANTIBODIES TO «BESNOITIA» SPP. IN THREE SPECIES OF FREERANGING OP
- `pensoft:bdj.12.e129087` [UNINOMIAL]  collected from plants and leafhoppers («Homoptera», Auchenorrhyncha) from rice. Moreover, 
- `pensoft:zookeys.1243.152263` [BINOMIAL] ng, Dasi; 16 Aug. 2016; NCHUZOOL 16034. «Ptychognathus lipkei »NK Ng, 2010: Philippines • 4 males (para
- `openalex:W4405013555` [BINOMIAL] ulex sarpangensis, a new species of the «subgenus Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `openalex:W4408298287` [BINOMIAL] om three opossum species, including the «Virginia opossum» (Didelphis virginiana, n = 33) from urb
- `openalex:W4408298287` [BINOMIAL] ibodies. While 3/33 (9.1%) samples from «Virginia opossum» showed positive reactivity by both meth
