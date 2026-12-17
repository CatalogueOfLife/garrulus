package org.catalogueoflife.garrulus.indexer.layer;

import java.util.List;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.work.Layer;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;

/**
 * One record of a harvest layer: the work with its source ({@code work.sourceId()}) set by the layer, and its
 * identifiers. The origin is left null; {@link LayerWriter} decides it. {@code declaredLanguage} is the language the
 * record declares for the article, as the layer read it (raw; it becomes DECLARED evidence of the layer), and
 * {@code texts} are further versions of its title and abstract. {@code titleLang} and {@code abstractLang} are the
 * language of the work's own title and abstract when the layer knows it (they are not the article's language when the
 * layer delivers a translation, as Magtech's English feed does). {@code pdfCandidates} are the links the record gives to the
 * article's PDF (any licence; {@link LayerWriter} stores them with the work). {@code licenceValues} are the raw licence
 * values of the record in its order ({@code work.license()} is the layer's reading of them); {@link LayerWriter} keeps
 * them for the work ({@code work_licence}).
 */
public record HarvestedWork(Work work, Layer layer, List<Identifier> ids, @Nullable String declaredLanguage,
    List<TextIn> texts, @Nullable String titleLang, @Nullable String abstractLang, List<PdfCandidate> pdfCandidates,
    List<String> licenceValues) {

  public HarvestedWork {
    texts = texts == null ? List.of() : List.copyOf(texts);
    pdfCandidates = pdfCandidates == null ? List.of() : List.copyOf(pdfCandidates);
    licenceValues = licenceValues == null ? List.of() : List.copyOf(licenceValues);
  }

  public HarvestedWork(Work work, Layer layer, List<Identifier> ids, @Nullable String declaredLanguage,
      List<TextIn> texts, @Nullable String titleLang, @Nullable String abstractLang, List<PdfCandidate> pdfCandidates) {
    this(work, layer, ids, declaredLanguage, texts, titleLang, abstractLang, pdfCandidates, List.of());
  }

  /** This record with its raw licence values. */
  public HarvestedWork withLicenceValues(List<String> values) {
    return new HarvestedWork(work, layer, ids, declaredLanguage, texts, titleLang, abstractLang, pdfCandidates, values);
  }

  public HarvestedWork(Work work, Layer layer, List<Identifier> ids, @Nullable String declaredLanguage,
      List<TextIn> texts, @Nullable String titleLang, @Nullable String abstractLang) {
    this(work, layer, ids, declaredLanguage, texts, titleLang, abstractLang, List.of());
  }

  /** This record with {@code more} added to its PDF candidates. */
  public HarvestedWork withPdfCandidates(List<PdfCandidate> more) {
    if (more.isEmpty()) return this;
    List<PdfCandidate> all = new java.util.ArrayList<>(pdfCandidates);
    all.addAll(more);
    return new HarvestedWork(work, layer, ids, declaredLanguage, texts, titleLang, abstractLang, all, licenceValues);
  }

  public HarvestedWork(Work work, Layer layer, List<Identifier> ids, @Nullable String declaredLanguage,
      List<TextIn> texts) {
    this(work, layer, ids, declaredLanguage, texts, null, null);
  }

  public HarvestedWork(Work work, Layer layer, List<Identifier> ids) {
    this(work, layer, ids, null, List.of(), null, null);
  }
}
