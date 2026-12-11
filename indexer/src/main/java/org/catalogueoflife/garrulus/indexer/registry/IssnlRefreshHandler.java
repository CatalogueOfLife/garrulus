package org.catalogueoflife.garrulus.indexer.registry;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.sql.DataSource;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.StreamingGet;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.catalogueoflife.garrulus.store.registry.IssnLinkMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code REFRESH_ISSNL}, payload {@code {}}: loads the ISSN to ISSN-L table of the ISSN International Centre into
 * {@code issn_link}. The zip (27 MB, refreshed daily by the ISSN IC) is streamed, never kept. The table is the entry whose
 * header line starts {@code ISSN<TAB>ISSN-L}, whatever its name: the IC renames its entries (since 2026-12-10 the zip
 * holds a readme {@code ISSN_ISSN-L_table.<date>.txt}, the table {@code <date>.ISSN-to-ISSN-L.txt} and the reverse
 * table {@code <date>.ISSN-L-to-ISSN.txt}, header {@code ISSN-L<TAB>ISSN}). Its rows are an ISSN and its ISSN-L, then
 * columns that are ignored (since 2026-12 a register code such as {@code ta}). The rows are COPYed into a session temp
 * table and upserted in the same transaction, so a broken download changes nothing. A zip without such an entry, or a
 * table without a valid row, is a WARN and the table is kept.
 * Switched off (the default, {@code garrulus.discovery.issnl.enabled}) the task ends DONE without a call: the
 * scheduler enqueues nothing then. The registry works without the table; it then matches by plain ISSN.
 *
 * <p>Like the XR zip, this is one large monthly download that does not fit {@code PoliteHttp} (it buffers the body and
 * has no stall timeout), so it uses {@link StreamingGet} with the same user agent and a read timeout.
 */
@Component
public class IssnlRefreshHandler implements TaskHandler {

  public static final String TYPE = "REFRESH_ISSNL";
  /** The table's header line starts with these two columns, tab-separated. */
  static final Pattern HEADER = Pattern.compile("(?i)ISSN\\tISSN-L(\\t.*)?");
  static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);
  private static final Logger LOG = LoggerFactory.getLogger(IssnlRefreshHandler.class);
  private static final Pattern ROW = Pattern.compile("\\d{4}-\\d{3}[\\dX]\\t\\d{4}-\\d{3}[\\dX](\\t.*)?");

  private final IssnLinkMapper links;
  private final DataSource dataSource;
  private final TransactionTemplate tx;
  private final HarvestOutage outage;
  private final boolean enabled;
  private final String url;
  private final Duration readTimeout;
  private final ServiceRegister services;

  public IssnlRefreshHandler(IssnLinkMapper links, DataSource dataSource, TransactionTemplate tx, HarvestOutage outage,
      @Value("${garrulus.discovery.issnl.enabled:false}") boolean enabled,
      @Value("${garrulus.discovery.issnl.url:https://www.issn.org/wp-content/uploads/2014/03/issnltables.zip}") String url,
      @Value("${garrulus.discovery.issnl.read-timeout:5m}") Duration readTimeout, ServiceRegister services) {
    this.links = links;
    this.dataSource = dataSource;
    this.tx = tx;
    this.outage = outage;
    this.enabled = enabled;
    this.url = url.strip();
    this.readTimeout = readTimeout;
    this.services = services;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    if (!enabled) {
      LOG.info("REFRESH_ISSNL: garrulus.discovery.issnl.enabled is off, no call made");
      return;
    }
    StreamingGet.Opened resp;
    try {
      resp = StreamingGet.open(URI.create(url), CONNECT_TIMEOUT, readTimeout, services);
    } catch (HttpProblem e) {
      if (!e.retryable()) throw e; // an unknown host is a mistyped URL, not an outage
      throw new ServiceOutageException("issn.org", outage.retryAt(), e);
    }
    HttpURLConnection conn = resp.connection();
    try {
      int status = resp.status();
      if (status >= 500 || status == 429) {
        throw new ServiceOutageException("issn.org", outage.retryAt(), new IOException("HTTP " + status + " for " + url));
      }
      if (status != 200) throw new IOException("HTTP " + status + " for " + url);
      long[] counts;
      try (ZipInputStream zip = new ZipInputStream(conn.getInputStream())) {
        BufferedReader table = null;
        for (ZipEntry e; table == null && (e = zip.getNextEntry()) != null; ) {
          // one reader per entry: the zip stream ends at the entry's end, so it never reads into the next one
          BufferedReader r = new BufferedReader(new InputStreamReader(zip, StandardCharsets.UTF_8));
          String head = r.readLine();
          if (head != null && HEADER.matcher(head.strip()).matches()) {
            table = r;
          } else {
            LOG.debug("REFRESH_ISSNL: entry {} is not the ISSN to ISSN-L table", e.getName());
          }
        }
        if (table == null) {
          LOG.warn("REFRESH_ISSNL: {} has no entry with the header ISSN<TAB>ISSN-L, issn_link kept", url);
          return;
        }
        BufferedReader rows = table;
        counts = tx.execute(s -> load(rows));
      } catch (java.util.zip.ZipException e) {
        throw e; // a file that is no zip: a failure, not an outage
      } catch (IOException | java.io.UncheckedIOException e) {
        throw new ServiceOutageException("issn.org", outage.retryAt(), e); // a download that broke off or stalled
      }
      if (counts[0] == 0) {
        LOG.warn("REFRESH_ISSNL: the table in {} has no valid row, issn_link kept", url);
      } else {
        LOG.info("REFRESH_ISSNL: {} rows read, {} issn_link rows written or changed", counts[0], counts[1]);
      }
    } finally {
      conn.disconnect();
    }
  }

  /**
   * COPYs the table's rows (header already read) into a temp table and upserts it, on the connection of the surrounding
   * transaction. Returns the rows read and the rows written or changed; with no valid row nothing is upserted.
   */
  private long[] load(BufferedReader r) {
    Connection c = DataSourceUtils.getConnection(dataSource);
    try {
      try (Statement st = c.createStatement()) {
        st.execute("CREATE TEMP TABLE issn_link_load (issn text, issn_l text) ON COMMIT DROP");
      }
      CopyIn in = c.unwrap(PGConnection.class).getCopyAPI()
          .copyIn("COPY issn_link_load (issn, issn_l) FROM STDIN");
      try {
        long read = 0;
        String line;
        while ((line = r.readLine()) != null) {
          line = line.strip(); // a CRLF file
          if (!ROW.matcher(line).matches() || Issn.normalise(line.substring(0, 9)) == null
              || Issn.normalise(line.substring(10, 19)) == null) {
            continue; // anything that is no pair of valid ISSNs
          }
          byte[] b = (line.substring(0, 19) + "\n").getBytes(StandardCharsets.UTF_8);
          in.writeToCopy(b, 0, b.length);
          read++;
        }
        in.endCopy();
        if (read == 0) return new long[] {0, 0};
        return new long[] {read, links.upsertFromTemp()};
      } catch (IOException | SQLException | RuntimeException e) {
        if (in.isActive()) in.cancelCopy();
        throw e;
      }
    } catch (SQLException e) {
      throw new IllegalStateException("issn_link load failed", e);
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    } finally {
      DataSourceUtils.releaseConnection(c, dataSource);
    }
  }
}
