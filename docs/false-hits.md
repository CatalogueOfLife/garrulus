# M7: false hits seen in production

Wrong names Garrulus found and listed, collected for the next judging step (`docs/judging.md`). Each row is a
name string as https://garrulus.app stores it; counts from `/api/names?q=` and `/api/works?name=<id>&mainSubjectOnly=true`
on the day seen. Add a row (or a work id to an existing one) whenever one turns up; fix nothing here by hand.

## Patterns

1. **Genus homonym of a product, database or method.** A lone capitalised word that is a COL genus, written in
   title case or at a sentence start: Multiplex (PCR), Xenium (10x Genomics platform), Scopus (Elsevier's citation
   database; also the hamerkop genus, *Scopus umbretta*). The title-case title is the worst place: every word is
   capitalised, so case gives no evidence there (`CLAUDE.md` "Modules", finder-core: "Title case is not handled").
2. **Genus plus an ordinary word read as a binomial.** The homonym followed by a lower-case English word: "Scopus data",
   "Scopus records", "Multiplex genome", "Xenium data", and the bad span "Fraxinus showing" of a real genus. These get rank
   SPECIES, so the front page's species-level preference (`isSpeciesLevel`) counts them as species.
3. **An abbreviation expanded to the wrong genus.** "S. aureus" (*Staphylococcus*) became "Scopus aureus", "M. musculus"
   (*Mus*) became "Multiplex musculus": the document's only genus starting with that letter was a false hit of pattern 1.
4. **An author's surname read as a genus.** A surname that is also a COL genus, in the authorship right after a name or
   in a citation: "Daidalotarsonemus annonae Sousa, Lofego, and Gondim Jr." gave the dolphin genus *Sousa*; "Sousa da
   Silva" gave "Sousa da". The author lexicon cannot help: it leaves out every word that is an accepted COL uninomial
   (`build-lexicon`), so the evidence must come from the position (after a binomial, followed by a comma, "et al.", "&",
   a year or another surname).
5. **An all-caps gene or protein acronym read as a genus.** "OSCA", the plant gene family of hyperosmolality-gated
   calcium channels, became the fly genus *Osca* (Diptera), a main subject of plant gene-family papers ("the OSCA family
   in *Betula platyphylla*", in Frontiers in Plant Science), and "OSCA gene" a binomial under it (pattern 2). The word is
   in capitals inside mixed-case text, the same title carries gene symbols built on it (BpOSCA1.2, CsOSCA), "gene" or
   "family" follows it, and a Diptera genus is the main subject in a plant journal.

## Cases

| Name | Id | Kind | Pattern | What it is | Works | Main subject | Example work | Seen |
|---|---|---|---|---|---|---|---|---|
| Multiplex | 11335 | UNINOMIAL | 1 | multiplex PCR, assay | 16 | 14 | 2221327 (front page lead) | 2026-12-11 |
| Multiplex genome | 661624 | BINOMIAL | 2 | "multiplex genome editing" | 17 | 0 | | 2026-12-11 |
| Multiplex sequencing | 150986 | BINOMIAL | 2 | method | 11 | 0 | | 2026-12-11 |
| Multiplex serum | 1266825 | BINOMIAL | 2 | assay | 2 | 1 | 136395 | 2026-12-11 |
| Multiplex musculus | 3636979 | ABBREVIATED | 3 | *Mus musculus* ("M. musculus") | 2 | 0 | | 2026-12-11 |
| Scopus | 75 | UNINOMIAL | 1 | the Scopus database (literature search methods) | 2210 | 73 | 2112277 | 2026-12-11 |
| Scopus data | 629518 | BINOMIAL | 2 | "Scopus data" | 12 | 4 | 291313 | 2026-12-11 |
| Scopus records | 365892 | BINOMIAL | 2 | "Scopus records" | 9 | 2 | 2027957 | 2026-12-11 |
| Scopus doi | 1234720 | ABBREVIATED | 2 | "Scopus doi" | 5 | 0 | | 2026-12-11 |
| Scopus aureus | 191991 | ABBREVIATED | 3 | *Staphylococcus aureus* ("S. aureus") | 4 | 0 | | 2026-12-11 |
| Xenium | 190672 | UNINOMIAL | 1 | 10x Genomics spatial platform | 17 | 10 | 2221298 | 2026-12-11 |
| Xenium data | 650169 | BINOMIAL | 2 | "Xenium data" (also Xenium codes, color, gene, human) | 3 | 0 | | 2026-12-11 |
| Sousa | 12207 | UNINOMIAL | 4 | the author Sousa ("Daidalotarsonemus annonae Sousa, Lofego, and Gondim Jr.") | 84 | 17 | 100843 | 2026-12-14 |
| Sousa da | 10320222 | BINOMIAL | 4 | "Sousa da Silva" | 8 | 0 | 2380564 | 2026-12-14 |
| Sousa doi | 1241867 | BINOMIAL | 2 | a citation "Sousa … doi" | 3 | 0 | 201857 | 2026-12-14 |
| Sousa cerevisiae | 1012627 | BINOMIAL | 3 | *Saccharomyces cerevisiae* ("S. cerevisiae") | 2 | 0 | 2349222 | 2026-12-14 |
| Sousaampereiramopseudomonas aeruginosa | 10745952 | BINOMIAL | – | run-together text (author names and *Pseudomonas aeruginosa*) | 1 | 0 | 2412035 | 2026-12-14 |
| Fraxinus showing | 8299199 | BINOMIAL | 2 | bad span: genus plus the next word | 1 | 1 | 2221303 | 2026-12-11 |
| Osca | 38343 | UNINOMIAL | 5 | the plant OSCA gene family (verbatim "OSCA"); all 6 main-subject works are OSCA gene-family papers (also 27945, 35092, 193647, 173739, 798475) | 36 | 6 | 2522165 | 2026-12-15 |
| Osca gene | 4657523 | BINOMIAL | 2, 5 | "OSCA gene (family)" | 17 | 3 | 164268 | 2026-12-15 |

Real uses exist: *Scopus umbretta* (647966, 11 works) is the hamerkop; *Sousa chinensis* (152253, 109 works), *S. plumbea*,
*S. sahulensis* and *S. teuszii* are humpback dolphins, so a lone "Sousa" in a cetacean paper is often right. A fix must keep the genus where the context is
zoological and the name is not followed by a database or method word; it is evidence for the judge, not a stop list.

## Ideas for M7 (not decided)

- **Evidence against a homonym:** a lexicon of product, database and method words (Scopus, Web of Science, Xenium,
  Visium, Multiplex, ...) as a judge feature, like the author and place lexicon; strongest when the word is the only
  name in the document and no rank, group or act word is near.
- **A following lower-case word that is a common English word** ("data", "records", "showing", "genome", "sequencing")
  is evidence against a binomial, unless the epithet is in COL under that genus.
- **An all-caps word inside mixed-case text** is evidence against a name (gene, protein and project acronyms such as
  OSCA), unless the whole title or text is in capitals (`AllCapsNames`); a gene-symbol shape built on the same word nearby
  (a short prefix, the word and a number: BpOSCA1.2, CsOSCA) or "gene", "family" or "protein" right after it make it near
  certain. Weaker: a genus whose group conflicts with the journal's taxonomic focus (a Diptera genus as the main subject
  in a plant journal).
- **Abbreviation expansion:** expand "S." only to a genus the judge accepted in the document, and prefer a COL genus
  whose species has that epithet (*Staphylococcus aureus*, *Mus musculus*) over the document's lone false-hit genus.
