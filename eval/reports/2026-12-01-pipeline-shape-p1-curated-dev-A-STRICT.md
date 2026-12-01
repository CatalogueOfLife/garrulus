# pipeline-shape-p1 on curated / dev (mode A, match STRICT)

Date: 2026-12-01

Documents: 29

Finder: pipeline 0.1.0-SNAPSHOT, config `0574406e7cff54e3c579cc41939e066e4cc300344a7f60b34489957301db89bf`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 181 | 11 | 24 | 0.943 | 0.883 | 0.912 |
| &nbsp;&nbsp;block:ABSTRACT | 50 | 3 | 5 | 0.943 | 0.909 | 0.926 |
| &nbsp;&nbsp;block:CAPTION | 21 | 0 | 10 | 1.000 | 0.677 | 0.808 |
| &nbsp;&nbsp;block:HEADING | 7 | 0 | 2 | 1.000 | 0.778 | 0.875 |
| &nbsp;&nbsp;block:PARAGRAPH | 93 | 4 | 4 | 0.959 | 0.959 | 0.959 |
| &nbsp;&nbsp;block:TABLE_CELL | 2 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 8 | 4 | 3 | 0.667 | 0.727 | 0.696 |
| &nbsp;&nbsp;kind:ABBREVIATED | 64 | 1 | 11 | 0.985 | 0.853 | 0.914 |
| &nbsp;&nbsp;kind:BINOMIAL | 75 | 2 | 5 | 0.974 | 0.938 | 0.955 |
| &nbsp;&nbsp;kind:UNINOMIAL | 42 | 8 | 8 | 0.840 | 0.840 | 0.840 |
| &nbsp;&nbsp;lang:en | 125 | 10 | 21 | 0.926 | 0.856 | 0.890 |
| &nbsp;&nbsp;lang:es | 3 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:fr | 19 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 34 | 1 | 3 | 0.971 | 0.919 | 0.944 |
| &nbsp;&nbsp;stratum:ACTS | 5 | 5 | 1 | 0.500 | 0.833 | 0.625 |
| &nbsp;&nbsp;stratum:BROAD_EN | 31 | 2 | 7 | 0.939 | 0.816 | 0.873 |
| &nbsp;&nbsp;stratum:NON_EN | 22 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:PENSOFT | 123 | 4 | 16 | 0.969 | 0.885 | 0.925 |
| acts | 6 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| contexts | 2 | 7 | 0 | 0.222 | 1.000 | 0.364 |
| main subject | 4 | 13 | 5 | 0.235 | 0.444 | 0.308 |
| authorship | 15 | 6 | 9 | 0.714 | 0.625 | 0.667 |

Gold names inside a longer rejected candidate (absorbed): 0

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (11 of 11 recorded)

- `openalex:W7114795836` [ABBREVIATED] probiotic candidates L. acidophilus and «L. delbrueckii» spp. bulgaricus, along with assessments
- `openalex:W4406679611` [UNINOMIAL]  four eastern communal conservancies in «Namibia» using questionnaire surveys administere
- `pensoft:phytokeys.238.118031` [UNINOMIAL] Crimea. “Ex «Tauria»”, P.S. Pallas in Herb. Bieberstein (lec
- `pensoft:bdj.12.e129087` [BINOMIAL] orph: Stroma arising from the larvae of «Lepidoptera larva» buried in soil, solitary or multiple, b
- `pensoft:zookeys.1243.152263` [BINOMIAL] ng, Dasi; 16 Aug. 2016; NCHUZOOL 16034. «Ptychognathus lipkei» NK Ng, 2010: Philippines • 4 males (par
- `openalex:W4405013555` [UNINOMIAL] angensis, a new species of the subgenus «Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `pensoft:phytokeys.238.118031` [UNINOMIAL] Crimea. “Ex Tauria”, P.S. «Pallas» in Herb. Bieberstein (lectotype LE01043
- `openalex:W4405013555` [UNINOMIAL] Culiciomyia Theobald of the genus Culex «Linnaeus» (Diptera: Culicidae) from Bhutan
- `openalex:W4405013555` [UNINOMIAL] a Theobald of the genus Culex Linnaeus («Diptera»: Culicidae) from Bhutan
- `openalex:W4405013555` [UNINOMIAL] d of the genus Culex Linnaeus (Diptera: «Culicidae») from Bhutan
- `openalex:W4405013555` [UNINOMIAL] Culiciomyia Theobald of the genus Culex «Linnaeus» is described from larvae found in a str

## False negatives (24 of 24 recorded)

- `openalex:W7114795836` [UNINOMIAL] «Gracilaria» sp. is widely recognized as a rich sour
- `openalex:W4414865928` [UNINOMIAL] the WHO-IWGE (Informal Working Group on «Echinococcosis») CE1-CE3 hydatid cysts. Differentials i
- `openalex:W4408298287` [UNINOMIAL] ANTIBODIES TO «BESNOITIA» SPP. IN THREE SPECIES OF FREERANGING OP
- `pensoft:zookeys.1260.128800` [UNINOMIAL] Order «Didelphimorpha» Gill, 1872
- `pensoft:bdj.13.e144840` [UNINOMIAL] Spatial distribution of «Carex» species
- `pensoft:phytokeys.238.118031` [ABBREVIATED] ces in the Cytisus ratisbonensis group A«C. borysthenicus»BC. cinereusCC. kreczetovicziiDC. lithua
- `pensoft:bdj.12.e129087` [UNINOMIAL] orph: Stroma arising from the larvae of «Lepidoptera» larva buried in soil, solitary or multi
- `pensoft:zookeys.1243.152263` [BINOMIAL] 7 Jul. 1990; ZRC 2008.0035 (labeled as “«Cognatus benokiensis»” in NK Ng 2006’s dissertation). Taiwan 
- `openalex:W4405013555` [BINOMIAL] ulex sarpangensis, a new species of the «subgenus Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `openalex:W7114795836` [ABBREVIATED] probiotic candidates L. acidophilus and «L. delbrueckii spp. bulgaricus», along with assessments of the prebioti
- `openalex:W4408298287` [UNINOMIAL] N THREE SPECIES OF FREERANGING OPOSSUM («DIDELPHIS» SPP.) IN FLORIDA, USA, AND BRAZIL
- `pensoft:phytokeys.238.118031` [ABBREVIATED] s ratisbonensis group AC. borysthenicusB«C. cinereus»CC. kreczetovicziiDC. lithuanicusEC. pol
- `pensoft:bdj.12.e129087` [UNINOMIAL]  collected from plants and leafhoppers («Homoptera», Auchenorrhyncha) from rice. Moreover, 
- `pensoft:zookeys.1243.152263` [BINOMIAL] ng, Dasi; 16 Aug. 2016; NCHUZOOL 16034. «Ptychognathus lipkei »NK Ng, 2010: Philippines • 4 males (para
- `openalex:W4408298287` [BINOMIAL] om three opossum species, including the «Virginia opossum» (Didelphis virginiana, n = 33) from urb
- `pensoft:phytokeys.238.118031` [ABBREVIATED] sis group AC. borysthenicusBC. cinereusC«C. kreczetoviczii»DC. lithuanicusEC. polonicusFC. ratisbon
- `openalex:W4408298287` [BINOMIAL] ibodies. While 3/33 (9.1%) samples from «Virginia opossum» showed positive reactivity by both meth
- `pensoft:phytokeys.238.118031` [ABBREVIATED] sthenicusBC. cinereusCC. kreczetovicziiD«C. lithuanicus»EC. polonicusFC. ratisbonensisGC. ruthen
- `pensoft:phytokeys.238.118031` [ABBREVIATED] nereusCC. kreczetovicziiDC. lithuanicusE«C. polonicus»FC. ratisbonensisGC. ruthenicusHC. semer
- `pensoft:phytokeys.238.118031` [ABBREVIATED] czetovicziiDC. lithuanicusEC. polonicusF«C. ratisbonensis»GC. ruthenicusHC. semerenkoanusIC. elong
- `pensoft:phytokeys.238.118031` [ABBREVIATED] thuanicusEC. polonicusFC. ratisbonensisG«C. ruthenicus»HC. semerenkoanusIC. elongatusJC. wulffi
- `pensoft:phytokeys.238.118031` [ABBREVIATED] olonicusFC. ratisbonensisGC. ruthenicusH«C. semerenkoanus»IC. elongatusJC. wulffii. Scale bars: 1 
- `pensoft:phytokeys.238.118031` [ABBREVIATED] bonensisGC. ruthenicusHC. semerenkoanusI«C. elongatus»JC. wulffii. Scale bars: 1 mm.
- `pensoft:phytokeys.238.118031` [ABBREVIATED] uthenicusHC. semerenkoanusIC. elongatusJ«C. wulffii». Scale bars: 1 mm.
