# pipeline-evidence-p11 on curated / dev (mode A, match STRICT)

Date: 2026-12-02

Documents: 29

Finder: pipeline 0.1.0-SNAPSHOT, config `efd874493a26af035f8149b50a664fa301c4419d074a585f454623ab5b6288cd`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 197 | 6 | 8 | 0.970 | 0.961 | 0.966 |
| &nbsp;&nbsp;block:ABSTRACT | 51 | 2 | 4 | 0.962 | 0.927 | 0.944 |
| &nbsp;&nbsp;block:CAPTION | 31 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:HEADING | 9 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:PARAGRAPH | 96 | 1 | 1 | 0.990 | 0.990 | 0.990 |
| &nbsp;&nbsp;block:TABLE_CELL | 2 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 8 | 3 | 3 | 0.727 | 0.727 | 0.727 |
| &nbsp;&nbsp;kind:ABBREVIATED | 74 | 1 | 1 | 0.987 | 0.987 | 0.987 |
| &nbsp;&nbsp;kind:BINOMIAL | 76 | 1 | 4 | 0.987 | 0.950 | 0.968 |
| &nbsp;&nbsp;kind:UNINOMIAL | 47 | 4 | 3 | 0.922 | 0.940 | 0.931 |
| &nbsp;&nbsp;lang:en | 138 | 6 | 8 | 0.958 | 0.945 | 0.952 |
| &nbsp;&nbsp;lang:es | 3 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:fr | 19 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 37 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:ACTS | 5 | 4 | 1 | 0.556 | 0.833 | 0.667 |
| &nbsp;&nbsp;stratum:BROAD_EN | 32 | 1 | 6 | 0.970 | 0.842 | 0.901 |
| &nbsp;&nbsp;stratum:NON_EN | 22 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:PENSOFT | 138 | 1 | 1 | 0.993 | 0.993 | 0.993 |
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

## False positives (6 of 6 recorded)

- `openalex:W7114795836` [ABBREVIATED] probiotic candidates L. acidophilus and «L. delbrueckii» spp. bulgaricus, along with assessments
- `pensoft:zookeys.1243.152263` [BINOMIAL] ng, Dasi; 16 Aug. 2016; NCHUZOOL 16034. «Ptychognathus lipkei» NK Ng, 2010: Philippines • 4 males (par
- `openalex:W4405013555` [UNINOMIAL] angensis, a new species of the subgenus «Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `openalex:W4405013555` [UNINOMIAL] a Theobald of the genus Culex Linnaeus («Diptera»: Culicidae) from Bhutan
- `openalex:W4405013555` [UNINOMIAL] d of the genus Culex Linnaeus (Diptera: «Culicidae») from Bhutan
- `openalex:W4405013555` [UNINOMIAL] sp. nov. The species is a member of the «Fragilis» Group. The fourth-instar larva is descr

## False negatives (8 of 8 recorded)

- `openalex:W7114795836` [ABBREVIATED] probiotic candidates L. acidophilus and «L. delbrueckii spp. bulgaricus», along with assessments of the prebioti
- `openalex:W4414865928` [UNINOMIAL] the WHO-IWGE (Informal Working Group on «Echinococcosis») CE1-CE3 hydatid cysts. Differentials i
- `openalex:W4408298287` [UNINOMIAL] ANTIBODIES TO «BESNOITIA» SPP. IN THREE SPECIES OF FREERANGING OP
- `pensoft:zookeys.1243.152263` [BINOMIAL] ng, Dasi; 16 Aug. 2016; NCHUZOOL 16034. «Ptychognathus lipkei »NK Ng, 2010: Philippines • 4 males (para
- `openalex:W4405013555` [BINOMIAL] ulex sarpangensis, a new species of the «subgenus Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `openalex:W4408298287` [UNINOMIAL] N THREE SPECIES OF FREERANGING OPOSSUM («DIDELPHIS» SPP.) IN FLORIDA, USA, AND BRAZIL
- `openalex:W4408298287` [BINOMIAL] om three opossum species, including the «Virginia opossum» (Didelphis virginiana, n = 33) from urb
- `openalex:W4408298287` [BINOMIAL] ibodies. While 3/33 (9.1%) samples from «Virginia opossum» showed positive reactivity by both meth
