package org.catalogueoflife.garrulus.store.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class WorkPdfMapperIT extends AbstractPostgresIT {

  static final Set<String> OPEN = Set.of("cc-by", "cc0");

  @Autowired WorkPdfMapper pdfs;
  @Autowired JdbcTemplate jdbc;

  private long work(String licence) {
    return jdbc.queryForObject("INSERT INTO work (origin, title, license) VALUES ('LIVE', 'pdf test', ?) RETURNING id",
        Long.class, licence);
  }

  private static WorkPdf pdf(long w, String sha, String url, String store, String licence, long bytes) {
    return new WorkPdf(w, sha, url, bytes, store, licence, null);
  }

  @Test
  void insertIsIdempotent() {
    long w = work("cc-by");
    assertThat(pdfs.insert(pdf(w, "sha-i1", "https://a.example/a.pdf", "OPEN", "cc-by", 100))).isEqualTo(1);
    assertThat(pdfs.insert(pdf(w, "sha-i1", "https://other.example/a.pdf", "CLOSED", null, 999))).isZero();
    List<WorkPdf> rows = pdfs.forWork(w);
    assertThat(rows).hasSize(1);
    WorkPdf p = rows.get(0);
    assertThat(p.url()).isEqualTo("https://a.example/a.pdf");
    assertThat(p.store()).isEqualTo("OPEN");
    assertThat(p.bytes()).isEqualTo(100);
    assertThat(p.licence()).isEqualTo("cc-by");
    assertThat(p.fetchedAt()).isNotNull();
    // the same bytes held by another work
    long w2 = work("cc-by");
    pdfs.insert(pdf(w2, "sha-i1", "https://a.example/a.pdf", "OPEN", "cc-by", 100));
    assertThat(pdfs.countSha("sha-i1", "OPEN")).isEqualTo(2);
    assertThat(pdfs.countSha("sha-i1", "CLOSED")).isZero();
    assertThat(pdfs.delete(w, "sha-i1")).isEqualTo(1);
    assertThat(pdfs.countSha("sha-i1", "OPEN")).isEqualTo(1);
    assertThat(pdfs.delete(w, "sha-i1")).isZero();
  }

  @Test
  void mismatchedStoresFollowTheLicence() {
    long okOpen = work("cc-by");
    long okClosed = work("cc-by-nc");
    long openNowClosed = work("cc-by-nc"); // licence changed: open store must close
    long closedNowOpen = work("cc0"); // licence changed: closed store may open
    long noLicenceOpen = work(null); // no licence is closed
    long noLicenceClosed = work(null);
    pdfs.insert(pdf(okOpen, "sha-m1", "https://m.example/1.pdf", "OPEN", "cc-by", 1));
    pdfs.insert(pdf(okClosed, "sha-m2", "https://m.example/2.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(openNowClosed, "sha-m3", "https://m.example/3.pdf", "OPEN", "cc-by", 1));
    pdfs.insert(pdf(closedNowOpen, "sha-m4", "https://m.example/4.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(noLicenceOpen, "sha-m5", "https://m.example/5.pdf", "OPEN", "cc-by", 1));
    pdfs.insert(pdf(noLicenceClosed, "sha-m6", "https://m.example/6.pdf", "CLOSED", null, 1));
    assertThat(pdfs.mismatchedStores(OPEN, 1000)).extracting(WorkPdf::sha256)
        .containsExactlyInAnyOrder("sha-m3", "sha-m4", "sha-m5");
    assertThat(pdfs.mismatchedStores(OPEN, 2)).hasSize(2);
    // no open licence at all: every OPEN row is a mismatch
    assertThat(pdfs.mismatchedStores(Set.of(), 1000)).extracting(WorkPdf::sha256)
        .contains("sha-m1", "sha-m3", "sha-m5").doesNotContain("sha-m2", "sha-m4", "sha-m6");
    assertThat(pdfs.setStore(openNowClosed, "sha-m3", "CLOSED")).isEqualTo(1);
    assertThat(pdfs.mismatchedStores(OPEN, 1000)).extracting(WorkPdf::sha256)
        .containsExactlyInAnyOrder("sha-m4", "sha-m5");
    assertThat(pdfs.forWork(openNowClosed).get(0).store()).isEqualTo("CLOSED");
  }

  @Test
  void sizesPerStore() {
    long w = work("cc-by");
    Instant before = Instant.now().minus(1, ChronoUnit.MINUTES);
    var base = pdfs.sizes();
    long openFiles = base.stream().filter(s -> s.store().equals("OPEN")).mapToLong(WorkPdfMapper.StoreSize::files).sum();
    long openBytes = base.stream().filter(s -> s.store().equals("OPEN")).mapToLong(WorkPdfMapper.StoreSize::bytes).sum();
    long closedFiles = base.stream().filter(s -> s.store().equals("CLOSED")).mapToLong(WorkPdfMapper.StoreSize::files).sum();
    long since = pdfs.bytesSince(before);
    pdfs.insert(pdf(w, "sha-s1", "https://s.example/1.pdf", "OPEN", "cc-by", 1000));
    pdfs.insert(pdf(w, "sha-s2", "https://s.example/2.pdf", "OPEN", "cc-by", 500));
    pdfs.insert(pdf(w, "sha-s3", "https://s.example/3.pdf", "CLOSED", null, 70));
    var now = pdfs.sizes();
    var open = now.stream().filter(s -> s.store().equals("OPEN")).findFirst().orElseThrow();
    assertThat(open.files()).isEqualTo(openFiles + 2);
    assertThat(open.bytes()).isEqualTo(openBytes + 1500);
    assertThat(now.stream().filter(s -> s.store().equals("CLOSED")).findFirst().orElseThrow().files())
        .isEqualTo(closedFiles + 1);
    assertThat(pdfs.bytesSince(before)).isEqualTo(since + 1570);
    // a PDF a second work shares is one file
    pdfs.insert(pdf(work("cc-by"), "sha-s1", "https://s.example/1.pdf", "OPEN", "cc-by", 1000));
    var shared = pdfs.sizes().stream().filter(s -> s.store().equals("OPEN")).findFirst().orElseThrow();
    assertThat(shared.files()).isEqualTo(openFiles + 2);
    assertThat(shared.bytes()).isEqualTo(openBytes + 1500);
    assertThat(pdfs.bytesSince(Instant.now().plus(1, ChronoUnit.HOURS))).isZero();
  }

  @Test
  void closedOnHostsMatchesTheCrawlerKey() {
    long w = work(null);
    pdfs.insert(pdf(w, "sha-h1", "https://Res.Example/files/a.pdf?x=1", "CLOSED", null, 1));
    pdfs.insert(pdf(w, "sha-h2", "https://res.example:443/b.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(w, "sha-h3", "http://res.example:8080/c.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(w, "sha-h4", "https://res.example/d.pdf", "OPEN", "cc-by", 1));
    pdfs.insert(pdf(w, "sha-h5", "https://other.example/e.pdf", "CLOSED", null, 1));
    assertThat(pdfs.closedOnHosts(List.of("https://res.example"))).extracting(WorkPdf::sha256)
        .containsExactlyInAnyOrder("sha-h1", "sha-h2");
    assertThat(pdfs.closedOnHosts(List.of("http://res.example:8080", "https://other.example")))
        .extracting(WorkPdf::sha256).containsExactlyInAnyOrder("sha-h3", "sha-h5");
    assertThat(pdfs.closedOnHosts(List.of())).isEmpty();
  }

  @Test
  void moveAllDropsShasTheSurvivorHas() {
    long from = work(null);
    long to = work(null);
    pdfs.insert(pdf(from, "sha-mv1", "https://v.example/1.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(from, "sha-mv2", "https://v.example/2.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(to, "sha-mv1", "https://v.example/1.pdf", "CLOSED", null, 1));
    assertThat(pdfs.moveAll(from, to)).isEqualTo(1);
    assertThat(pdfs.forWork(to)).extracting(WorkPdf::sha256).containsExactlyInAnyOrder("sha-mv1", "sha-mv2");
    assertThat(pdfs.forWork(from)).extracting(WorkPdf::sha256).containsExactly("sha-mv1");
  }
}
