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
    assertThat(pdfs.bytesSince(before)).isEqualTo(since + 1570); // the shared file was fetched once
    assertThat(pdfs.bytesSince(Instant.now().plus(1, ChronoUnit.HOURS))).isZero();
  }

  @Test
  void closedOnHostsMatchesTheHostWhateverTheSchemeOrPort() {
    long w = work(null);
    pdfs.insert(pdf(w, "sha-h1", "https://Res.Example/files/a.pdf?x=1", "CLOSED", null, 1));
    pdfs.insert(pdf(w, "sha-h2", "https://res.example:443/b.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(w, "sha-h3", "http://res.example:8080/c.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(w, "sha-h4", "https://res.example/d.pdf", "OPEN", "cc-by", 1));
    pdfs.insert(pdf(w, "sha-h5", "https://other.example/e.pdf", "CLOSED", null, 1));
    assertThat(pdfs.closedOnHosts(List.of("res.example"))).extracting(WorkPdf::sha256)
        .containsExactlyInAnyOrder("sha-h1", "sha-h2", "sha-h3");
    assertThat(pdfs.closedOnHosts(List.of("Other.Example"))).extracting(WorkPdf::sha256).containsExactly("sha-h5");
    assertThat(pdfs.closedOnHosts(List.of())).isEmpty();
  }

  @Test
  void closedOnHostsMatchesTheHostThatServedThePdf() {
    long w = work(null);
    pdfs.insert(new WorkPdf(w, "sha-f1", "https://doi-like.example/a.pdf", 1, "CLOSED", null, null,
        "http://served.example/files/a.pdf"));
    pdfs.insert(pdf(w, "sha-f2", "https://doi-like.example/b.pdf", "CLOSED", null, 1));
    assertThat(pdfs.forWork(w)).filteredOn(p -> p.sha256().equals("sha-f1")).singleElement()
        .extracting(WorkPdf::finalUrl).isEqualTo("http://served.example/files/a.pdf");
    assertThat(pdfs.closedOnHosts(List.of("served.example"))).extracting(WorkPdf::sha256).containsExactly("sha-f1");
    assertThat(pdfs.closedOnHosts(List.of("doi-like.example"))).extracting(WorkPdf::sha256)
        .containsExactlyInAnyOrder("sha-f1", "sha-f2");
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

  @Test
  void mismatchedStoresPageByCursor() {
    long a = work("cc-by-nc");
    long b = work("cc-by-nc");
    long c = work("cc-by-nc");
    pdfs.insert(pdf(a, "sha-c1", "https://c.example/1.pdf", "OPEN", "cc-by", 1));
    pdfs.insert(pdf(b, "sha-c2", "https://c.example/2.pdf", "OPEN", "cc-by", 1));
    pdfs.insert(pdf(b, "sha-c3", "https://c.example/3.pdf", "OPEN", "cc-by", 1));
    pdfs.insert(pdf(c, "sha-c4", "https://c.example/4.pdf", "OPEN", "cc-by", 1));
    // rows that stay mismatched (their file is missing) must not hold the next page back
    List<WorkPdf> p1 = pdfs.mismatchedStores(OPEN, a, "", 2);
    assertThat(p1).extracting(WorkPdf::sha256).containsExactly("sha-c1", "sha-c2");
    WorkPdf last = p1.get(1);
    List<WorkPdf> p2 = pdfs.mismatchedStores(OPEN, last.workId(), last.sha256(), 2);
    assertThat(p2).extracting(WorkPdf::sha256).containsExactly("sha-c3", "sha-c4");
    WorkPdf last2 = p2.get(1);
    assertThat(pdfs.mismatchedStores(OPEN, last2.workId(), last2.sha256(), 2)).isEmpty();
  }

  @Test
  void closedOnHostsIgnoresUserInfoAndPages() {
    long w = work(null);
    pdfs.insert(pdf(w, "sha-u1", "https://user:secret@Creds.Example/a.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(w, "sha-u2", "http://tok@creds.example:80/b.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(w, "sha-u3", "https://tok@creds.example:8443/c.pdf", "CLOSED", null, 1));
    pdfs.insert(pdf(w, "sha-u4", "https://other.example/d.pdf?next=https://creds.example/", "CLOSED", null, 1));
    assertThat(pdfs.closedOnHosts(List.of("creds.example")))
        .extracting(WorkPdf::sha256).containsExactlyInAnyOrder("sha-u1", "sha-u2", "sha-u3");
    List<WorkPdf> page = pdfs.closedOnHostsPage(List.of("creds.example"), w, "", 1);
    assertThat(page).extracting(WorkPdf::sha256).containsExactly("sha-u1");
    assertThat(pdfs.closedOnHostsPage(List.of("creds.example"), w, "sha-u1", 5))
        .extracting(WorkPdf::sha256).containsExactly("sha-u2", "sha-u3");
  }

  @Test
  void workIdsWithPdfAndBySha() {
    long a = work("cc-by");
    long b = work("cc-by");
    long c = work("cc-by");
    pdfs.insert(pdf(a, "sha-w1", "https://w.example/1.pdf", "OPEN", "cc-by", 1));
    pdfs.insert(pdf(a, "sha-w2", "https://w.example/2.pdf", "OPEN", "cc-by", 1));
    pdfs.insert(pdf(c, "sha-w1", "https://w.example/1.pdf", "CLOSED", null, 1));
    assertThat(pdfs.workIdsWithPdf(a - 1, 10)).contains(a, c).doesNotContain(b);
    assertThat(pdfs.workIdsWithPdf(a - 1, 10).stream().filter(id -> id == a).count()).isEqualTo(1);
    assertThat(pdfs.workIdsWithPdf(a, 1)).containsExactly(c);
    assertThat(pdfs.workIdsBySha("sha-w1", "OPEN")).containsExactly(a);
    assertThat(pdfs.workIdsBySha("sha-w1", "CLOSED")).containsExactly(c);
  }
}
