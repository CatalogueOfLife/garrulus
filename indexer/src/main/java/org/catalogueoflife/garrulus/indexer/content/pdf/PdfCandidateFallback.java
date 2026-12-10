package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.util.List;
import org.catalogueoflife.garrulus.store.content.WorkPdfLink;
import org.catalogueoflife.garrulus.store.work.Work;

/**
 * Finds a PDF candidate for a work that has none left to try (the landing-page fallback: the DOI's landing page and its
 * {@code citation_pdf_url}). Optional: {@link PdfRoute} asks the bean when there is one.
 */
public interface PdfCandidateFallback {

  /** True when the fallback may find a candidate for the work (the PDF route then applies without stored candidates). */
  boolean applies(Work w);

  /**
   * Looks for candidates, stores them ({@code work_pdf_link}) and returns them; empty when there is none. May throw what
   * the PDF route throws (an outage, a spent cap).
   */
  List<WorkPdfLink> find(Work w);
}
