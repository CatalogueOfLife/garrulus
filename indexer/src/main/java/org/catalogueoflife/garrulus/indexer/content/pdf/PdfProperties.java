package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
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
  private final Duration downloadTimeout;
  private final Duration grobidTimeout;

  /** The default of {@code garrulus.content.pdf.download-timeout}. */
  public static final Duration DOWNLOAD_TIMEOUT = Duration.ofMinutes(5);
  /** The default of {@code garrulus.content.pdf.grobid-timeout}. */
  public static final Duration GROBID_TIMEOUT = Duration.ofMinutes(5);

  /** The defaults for everything not given (tests). */
  public PdfProperties(boolean enabled, String grobidUrl, long maxBytes, int dailyCap, int hostRefusals,
      String maxStoreBytes) {
    this(enabled, grobidUrl, maxBytes, dailyCap, hostRefusals, maxStoreBytes, DOWNLOAD_TIMEOUT, GROBID_TIMEOUT);
  }

  @Autowired
  public PdfProperties(
      @Value("${garrulus.content.pdf.enabled:true}") boolean enabled,
      @Value("${garrulus.content.pdf.grobid-url:}") String grobidUrl,
      @Value("${garrulus.content.pdf.max-bytes:104857600}") long maxBytes,
      @Value("${garrulus.content.pdf.daily-cap:5000}") int dailyCap,
      @Value("${garrulus.content.pdf.host-refusals:5}") int hostRefusals,
      @Value("${garrulus.content.pdf.max-store-bytes:}") String maxStoreBytes,
      @Value("${garrulus.content.pdf.download-timeout:5m}") Duration downloadTimeout,
      @Value("${garrulus.content.pdf.grobid-timeout:5m}") Duration grobidTimeout) {
    this.enabled = enabled;
    this.grobidUrl = grobidUrl == null || grobidUrl.isBlank() ? null : grobidUrl.strip();
    this.maxBytes = maxBytes;
    this.dailyCap = dailyCap;
    this.hostRefusals = hostRefusals;
    this.maxStoreBytes = maxStoreBytes == null || maxStoreBytes.isBlank() ? null
        : DataSize.parse(maxStoreBytes.strip()).toBytes();
    this.downloadTimeout = downloadTimeout;
    this.grobidTimeout = grobidTimeout;
  }

  private PdfProperties(PdfProperties p, Duration downloadTimeout, Duration grobidTimeout) {
    this.enabled = p.enabled;
    this.grobidUrl = p.grobidUrl;
    this.maxBytes = p.maxBytes;
    this.dailyCap = p.dailyCap;
    this.hostRefusals = p.hostRefusals;
    this.maxStoreBytes = p.maxStoreBytes;
    this.downloadTimeout = downloadTimeout;
    this.grobidTimeout = grobidTimeout;
  }

  /** A copy with another download deadline (tests). */
  public PdfProperties withDownloadTimeout(Duration d) {
    return new PdfProperties(this, d, grobidTimeout);
  }

  /** A copy with another GROBID timeout (tests). */
  public PdfProperties withGrobidTimeout(Duration d) {
    return new PdfProperties(this, downloadTimeout, d);
  }

  /**
   * How long GROBID may take for one PDF ({@code garrulus.content.pdf.grobid-timeout}, {@code 5m}): a PDF it does not
   * finish in that time is unreadable for that GROBID version (marked, not an outage).
   */
  public Duration grobidTimeout() {
    return grobidTimeout;
  }

  /**
   * The longest one PDF download may take, headers and body together ({@code garrulus.content.pdf.download-timeout},
   * {@code 5m}): a slower or stalled host is cut off and the candidate is {@code DOWN}.
   */
  public Duration downloadTimeout() {
    return downloadTimeout;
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
