package org.catalogueoflife.garrulus.store.content;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** A stored candidate PDF link ({@code work_pdf_link}); {@code lastTry} and {@code outcome} are null until it was tried. */
public record WorkPdfLink(long workId, String url, String origin, @Nullable String licence, boolean repository,
    @Nullable Instant lastTry, @Nullable String outcome) {
}
