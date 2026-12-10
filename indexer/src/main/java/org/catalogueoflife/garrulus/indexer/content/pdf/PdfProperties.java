package org.catalogueoflife.garrulus.indexer.content.pdf;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

/**
 * Configuration of the PDF route ({@code garrulus.content.pdf.*}). On by default, but off without a GROBID URL
 * ({@code GARRULUS_GROBID_URL}): works then keep their abstract level.
 */
@Component
public class PdfProperties {

  private final boolean enabled;
  private final @Nullable String grobidUrl;
  private final long maxBytes;
  private final int dailyCap;
  private final int hostRefusals;
  private final @Nullable Long maxStoreBytes;

  public PdfProperties(
      @Value("${garrulus.content.pdf.enabled:true}") boolean enabled,
      @Value("${garrulus.content.pdf.grobid-url:}") String grobidUrl,
      @Value("${garrulus.content.pdf.max-bytes:104857600}") long maxBytes,
      @Value("${garrulus.content.pdf.daily-cap:5000}") int dailyCap,
      @Value("${garrulus.content.pdf.host-refusals:5}") int hostRefusals,
      @Value("${garrulus.content.pdf.max-store-bytes:}") String maxStoreBytes) {
    this.enabled = enabled;
    this.grobidUrl = grobidUrl == null || grobidUrl.isBlank() ? null : grobidUrl.strip();
    this.maxBytes = maxBytes;
    this.dailyCap = dailyCap;
    this.hostRefusals = hostRefusals;
    this.maxStoreBytes = maxStoreBytes == null || maxStoreBytes.isBlank() ? null
        : DataSize.parse(maxStoreBytes.strip()).toBytes();
  }

  /** The switch; the route also needs {@link #grobidUrl()}. */
  public boolean enabled() {
    return enabled;
  }

  /** The local GROBID that reads the PDFs; null switches the route off. */
  public @Nullable String grobidUrl() {
    return grobidUrl;
  }

  /** The route runs: switched on and a GROBID configured. */
  public boolean active() {
    return enabled && grobidUrl != null;
  }

  /** The largest PDF fetched, in bytes; a larger body is read no further. */
  public long maxBytes() {
    return maxBytes;
  }

  /** PDF downloads a UTC day ({@code api_usage} service {@code PDF}); stored copies do not count. */
  public int dailyCap() {
    return dailyCap;
  }

  /** After this many refused PDF requests in a row a host is skipped for 30 days. */
  public int hostRefusals() {
    return hostRefusals;
  }

  /** The size of both PDF trees at which the route stops fetching (bytes, or a size such as {@code 5TB}); null = no cap. */
  public @Nullable Long maxStoreBytes() {
    return maxStoreBytes;
  }
}
