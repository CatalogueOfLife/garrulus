# pipeline on curated / dev (mode A, match STRICT)

Date: 2026-11-29

Documents: 31

Finder: pipeline 0.1.0-SNAPSHOT, config `5af6db8ca514bbf0581f1e77a241a66cb2bca27f2c3b550bc6e7b1deba92297c`, dictionary `316691`

OTU mentions (BOLD BINs and UNITE SHs, not scored as names): 0

| Metric | TP | FP | FN | Precision | Recall | F1 |
|---|---:|---:|---:|---:|---:|---:|
| names | 191 | 8 | 21 | 0.960 | 0.901 | 0.929 |
| &nbsp;&nbsp;block:ABSTRACT | 56 | 2 | 6 | 0.966 | 0.903 | 0.933 |
| &nbsp;&nbsp;block:CAPTION | 21 | 0 | 10 | 1.000 | 0.677 | 0.808 |
| &nbsp;&nbsp;block:HEADING | 8 | 0 | 1 | 1.000 | 0.889 | 0.941 |
| &nbsp;&nbsp;block:PARAGRAPH | 95 | 2 | 2 | 0.979 | 0.979 | 0.979 |
| &nbsp;&nbsp;block:TABLE_CELL | 2 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;block:TITLE | 9 | 4 | 2 | 0.692 | 0.818 | 0.750 |
| &nbsp;&nbsp;kind:ABBREVIATED | 66 | 1 | 11 | 0.985 | 0.857 | 0.917 |
| &nbsp;&nbsp;kind:BINOMIAL | 78 | 1 | 5 | 0.987 | 0.940 | 0.963 |
| &nbsp;&nbsp;kind:UNINOMIAL | 47 | 6 | 5 | 0.887 | 0.904 | 0.895 |
| &nbsp;&nbsp;lang:en | 132 | 8 | 21 | 0.943 | 0.863 | 0.901 |
| &nbsp;&nbsp;lang:es | 3 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:fr | 19 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;lang:und | 37 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:ACTS | 5 | 5 | 1 | 0.500 | 0.833 | 0.625 |
| &nbsp;&nbsp;stratum:BROAD_EN | 38 | 1 | 7 | 0.974 | 0.844 | 0.905 |
| &nbsp;&nbsp;stratum:NON_EN | 22 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| &nbsp;&nbsp;stratum:PENSOFT | 126 | 2 | 13 | 0.984 | 0.906 | 0.944 |
| acts | 6 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| contexts | 2 | 8 | 0 | 0.200 | 1.000 | 0.333 |
| main subject | 4 | 14 | 5 | 0.222 | 0.444 | 0.296 |
| authorship | 15 | 6 | 9 | 0.714 | 0.625 | 0.667 |

Authorship: on the matched spans of curated documents, the gold authorship against the mention's, whitespace ignored (a wrong one counts as FP and FN).

Name correct: of the matched spans whose gold has a full name, how many mentions carry that name (whitespace normalised). It does not change the name P/R/F1 above.

| Name correct | Correct | Matched | Rate |
|---|---:|---:|---:|
| names | 0 | 0 | 0.000 |

## False positives (8 of 8 recorded)

- `openalex:W7114795836` [ABBREVIATED] probiotic candidates L. acidophilus and «L. delbrueckii» spp. bulgaricus, along with assessments
- `pensoft:zookeys.1253.163155` [UNINOMIAL]  on each side, each row with 5–6 setae. «Scutellum» 1.4 × as broad as long, anterior pair o
- `pensoft:zookeys.1243.152263` [BINOMIAL] ng, Dasi; 16 Aug. 2016; NCHUZOOL 16034. «Ptychognathus lipkei» NK Ng, 2010: Philippines • 4 males (par
- `openalex:W4405013555` [UNINOMIAL] angensis, a new species of the subgenus «Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `openalex:W4405013555` [UNINOMIAL] Culiciomyia Theobald of the genus Culex «Linnaeus» (Diptera: Culicidae) from Bhutan
- `openalex:W4405013555` [UNINOMIAL] a Theobald of the genus Culex Linnaeus («Diptera»: Culicidae) from Bhutan
- `openalex:W4405013555` [UNINOMIAL] d of the genus Culex Linnaeus (Diptera: «Culicidae») from Bhutan
- `openalex:W4405013555` [UNINOMIAL] sp. nov. The species is a member of the «Fragilis» Group. The fourth-instar larva is descr

## False negatives (21 of 21 recorded)

- `openalex:W7114795836` [ABBREVIATED] probiotic candidates L. acidophilus and «L. delbrueckii spp. bulgaricus», along with assessments of the prebioti
- `openalex:W4414865928` [UNINOMIAL] the WHO-IWGE (Informal Working Group on «Echinococcosis») CE1-CE3 hydatid cysts. Differentials i
- `openalex:W4408298287` [UNINOMIAL] N THREE SPECIES OF FREERANGING OPOSSUM («DIDELPHIS» SPP.) IN FLORIDA, USA, AND BRAZIL
- `openalex:W4413897306` [UNINOMIAL] %14,6), Staphylococcus aureus (%9,3) ve «Klebsiella» spp.(%9,3) olmuştur.E. coli colistin, m
- `pensoft:zookeys.1260.128800` [UNINOMIAL] Order «Didelphimorpha» Gill, 1872
- `pensoft:phytokeys.238.118031` [ABBREVIATED] ces in the Cytisus ratisbonensis group A«C. borysthenicus»BC. cinereusCC. kreczetovicziiDC. lithua
- `pensoft:zookeys.1243.152263` [BINOMIAL] 7 Jul. 1990; ZRC 2008.0035 (labeled as “«Cognatus benokiensis»” in NK Ng 2006’s dissertation). Taiwan 
- `openalex:W4405013555` [BINOMIAL] ulex sarpangensis, a new species of the «subgenus Culiciomyia» Theobald of the genus Culex Linnaeus (D
- `openalex:W4408298287` [BINOMIAL] om three opossum species, including the «Virginia opossum» (Didelphis virginiana, n = 33) from urb
- `openalex:W4413897306` [UNINOMIAL] espit edilen etkenler Escherichia coli («E.coli») (%35,7), koagülaz negatif stafilokokla
- `pensoft:phytokeys.238.118031` [ABBREVIATED] s ratisbonensis group AC. borysthenicusB«C. cinereus»CC. kreczetovicziiDC. lithuanicusEC. pol
- `pensoft:zookeys.1243.152263` [BINOMIAL] ng, Dasi; 16 Aug. 2016; NCHUZOOL 16034. «Ptychognathus lipkei »NK Ng, 2010: Philippines • 4 males (para
- `openalex:W4408298287` [BINOMIAL] ibodies. While 3/33 (9.1%) samples from «Virginia opossum» showed positive reactivity by both meth
- `pensoft:phytokeys.238.118031` [ABBREVIATED] sis group AC. borysthenicusBC. cinereusC«C. kreczetoviczii»DC. lithuanicusEC. polonicusFC. ratisbon
- `pensoft:phytokeys.238.118031` [ABBREVIATED] sthenicusBC. cinereusCC. kreczetovicziiD«C. lithuanicus»EC. polonicusFC. ratisbonensisGC. ruthen
- `pensoft:phytokeys.238.118031` [ABBREVIATED] nereusCC. kreczetovicziiDC. lithuanicusE«C. polonicus»FC. ratisbonensisGC. ruthenicusHC. semer
- `pensoft:phytokeys.238.118031` [ABBREVIATED] czetovicziiDC. lithuanicusEC. polonicusF«C. ratisbonensis»GC. ruthenicusHC. semerenkoanusIC. elong
- `pensoft:phytokeys.238.118031` [ABBREVIATED] thuanicusEC. polonicusFC. ratisbonensisG«C. ruthenicus»HC. semerenkoanusIC. elongatusJC. wulffi
- `pensoft:phytokeys.238.118031` [ABBREVIATED] olonicusFC. ratisbonensisGC. ruthenicusH«C. semerenkoanus»IC. elongatusJC. wulffii. Scale bars: 1 
- `pensoft:phytokeys.238.118031` [ABBREVIATED] bonensisGC. ruthenicusHC. semerenkoanusI«C. elongatus»JC. wulffii. Scale bars: 1 mm.
- `pensoft:phytokeys.238.118031` [ABBREVIATED] uthenicusHC. semerenkoanusIC. elongatusJ«C. wulffii». Scale bars: 1 mm.
