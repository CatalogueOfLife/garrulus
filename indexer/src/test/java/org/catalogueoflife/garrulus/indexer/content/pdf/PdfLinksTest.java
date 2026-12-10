package org.catalogueoflife.garrulus.indexer.content.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PdfLinksTest {

  @SuppressWarnings("unchecked")
  @Test
  void normalisesDropsNonHttpAndDuplicatesAndWrites() {
    PdfLinkMapper mapper = mock(PdfLinkMapper.class);
    new PdfLinks(mapper).add(5L, List.of(
        new PdfCandidate("HTTPS://Pub.Example/a.pdf?utm_source=x", "OPENALEX", "cc-by", false),
        new PdfCandidate("https://pub.example/a.pdf", "OPENALEX", null, true),
        new PdfCandidate("ftp://pub.example/b.pdf", "OPENALEX", null, false),
        new PdfCandidate("not a url", "CROSSREF", null, false),
        new PdfCandidate("https://pub.example/c.pdf", "CROSSREF", null, false)));
    ArgumentCaptor<List<PdfCandidate>> c = ArgumentCaptor.forClass(List.class);
    verify(mapper).addAll(org.mockito.ArgumentMatchers.eq(5L), c.capture());
    assertThat(c.getValue()).containsExactly(
        new PdfCandidate("https://pub.example/a.pdf", "OPENALEX", "cc-by", true), // the duplicates are one link
        new PdfCandidate("https://pub.example/c.pdf", "CROSSREF", null, false));
  }

  @SuppressWarnings("unchecked")
  @Test
  void urlsOverTheCapAreSkipped() {
    PdfLinkMapper mapper = mock(PdfLinkMapper.class);
    String ok = "https://pub.example/" + "a".repeat(PdfLinks.MAX_URL_LENGTH - 20);
    String tooLong = "https://pub.example/" + "a".repeat(PdfLinks.MAX_URL_LENGTH);
    new PdfLinks(mapper).add(5L, List.of(new PdfCandidate(tooLong, "OPENALEX", null, false),
        new PdfCandidate(ok, "OPENALEX", null, false)));
    ArgumentCaptor<List<PdfCandidate>> c = ArgumentCaptor.forClass(List.class);
    verify(mapper).addAll(org.mockito.ArgumentMatchers.eq(5L), c.capture());
    assertThat(c.getValue()).containsExactly(new PdfCandidate(ok, "OPENALEX", null, false));

    PdfLinkMapper none = mock(PdfLinkMapper.class);
    new PdfLinks(none).add(5L, List.of(new PdfCandidate(tooLong, "OPENALEX", null, false)));
    verify(none, never()).addAll(anyLong(), anyList());
  }

  @Test
  void emptyListWritesNothing() {
    PdfLinkMapper mapper = mock(PdfLinkMapper.class);
    new PdfLinks(mapper).add(5L, List.of());
    new PdfLinks(mapper).add(5L, PdfLinks.none());
    verify(mapper, never()).addAll(anyLong(), anyList());
  }
}
