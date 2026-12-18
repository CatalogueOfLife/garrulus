package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.net.URI;
import org.jspecify.annotations.Nullable;

/**
 * The text of one article PDF for journal sampling ({@code SAMPLE_SOURCE}): fetched transiently, never stored and never
 * kept (see {@link GrobidSamplePdfText}).
 */
public interface SamplePdfText {

  /**
   * What a PDF gave: its {@code text}, or none; {@code later} when the PDF could not be asked for now (its host's
   * in-flight slot was busy) and the item is to be left out of the sample, not counted as an article without text;
   * {@code unavailable} when no PDF text can be had at all (no GROBID configured, the PDF route switched off, GROBID
   * unusable for good): a sample would be built without the text, so the journal is not measured.
   */
  record Result(@Nullable String text, boolean later, boolean unavailable) {

    /** No text, for good: not asked, not a PDF, unreadable, no text in it. The article counts with its title only. */
    public static final Result NONE = new Result(null, false, false);
    /** Not asked now: the sample leaves the article out. */
    public static final Result LATER = new Result(null, true, false);
    /** No PDF text can be had (no GROBID, or one that cannot be used): the journal is not measured now. */
    public static final Result UNAVAILABLE = new Result(null, false, true);

    public static Result of(String text) {
      return new Result(text, false, false);
    }
  }

  /** No PDF is ever read (a sampler without GROBID, tests). */
  SamplePdfText OFF = pdf -> Result.NONE;

  Result text(URI pdf);
}
