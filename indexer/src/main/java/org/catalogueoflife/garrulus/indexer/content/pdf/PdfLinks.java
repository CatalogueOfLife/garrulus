package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.springframework.stereotype.Component;

/**
 * Writes the PDF link candidates a layer or harvest found for a work ({@code work_pdf_link}). Every URL is normalised
 * ({@link WebUrls#normalise}); anything but http and https is dropped, and links to one URL become one candidate (the
 * first origin, the first licence there is, a repository link when any said so). Additive and idempotent: call it in the
 * transaction of the work's upsert.
 */
@Component
public class PdfLinks {

  /** A longer URL would overflow the btree key of {@code work_pdf_link} (work_id, url) and roll the whole upsert back. */
  static final int MAX_URL_LENGTH = 2000;

  private final PdfLinkMapper mapper;

  public PdfLinks(PdfLinkMapper mapper) {
    this.mapper = mapper;
  }

  public static List<PdfCandidate> none() {
    return List.of();
  }

  public void add(long workId, List<PdfCandidate> candidates) {
    if (candidates == null || candidates.isEmpty()) return;
    Map<String, PdfCandidate> byUrl = new LinkedHashMap<>();
    for (PdfCandidate c : candidates) {
      String url = WebUrls.normalise(c.url());
      if (url == null || url.length() > MAX_URL_LENGTH) continue;
      String scheme = url.substring(0, url.indexOf(':')).toLowerCase(Locale.ROOT);
      if (!scheme.equals("http") && !scheme.equals("https")) continue;
      byUrl.merge(url, new PdfCandidate(url, c.origin(), c.licence(), c.repository()),
          (a, b) -> new PdfCandidate(url, a.origin(), a.licence() != null ? a.licence() : b.licence(),
              a.repository() || b.repository()));
    }
    if (!byUrl.isEmpty()) mapper.addAll(workId, new ArrayList<>(byUrl.values()));
  }
}
