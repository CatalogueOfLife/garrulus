package org.catalogueoflife.garrulus.store.licence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LicenceStoreIT extends AbstractPostgresIT {

  @Autowired LicenceValueMapper values;
  @Autowired WorkLicenceMapper workLicences;
  @Autowired LicencePageMapper pages;
  @Autowired LicencePageReadMapper reads;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM work_licence");
    jdbc.update("DELETE FROM licence_page_read");
  }

  private long work() {
    return jdbc.queryForObject("INSERT INTO work (origin) VALUES ('LIVE') RETURNING id", Long.class);
  }

  @Test
  void valueIdsAreStable() {
    int a = values.idFor("http://creativecommons.org/licenses/by/4.0/");
    assertThat(values.idFor("http://creativecommons.org/licenses/by/4.0/")).isEqualTo(a);
    assertThat(values.idFor("https://example.org/licence")).isNotEqualTo(a);
    Instant t = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    assertThat(values.setCode(a, "cc-by", null, t)).isEqualTo(1);
    LicenceValue v = values.all().stream().filter(x -> x.id() == a).findFirst().orElseThrow();
    assertThat(v.code()).isEqualTo("cc-by");
    assertThat(v.interpretedAt()).isEqualTo(t);
    int p = values.idFor("https://journal.example/jour/about/editorialPolicies#openAccessPolicy");
    values.setCode(p, null, "journal.example/jour/about/editorialpolicies", t);
    assertThat(values.byPage("journal.example/jour/about/editorialpolicies")).extracting(LicenceValue::id)
        .containsExactly(p);
  }

  @Test
  void replaceWritesOnlyChanges() {
    long w = work();
    int a = values.idFor("value a");
    int b = values.idFor("value b");
    int c = values.idFor("value c");
    Instant t = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    assertThat(workLicences.replace(w, "CROSSREF", List.of(a, b), t)).isEqualTo(2);
    assertThat(workLicences.replace(w, "CROSSREF", List.of(a, b), t.plusSeconds(5))).isZero();
    assertThat(workLicences.forWork(w)).extracting(WorkLicence::valueId).containsExactly(a, b);
    assertThat(workLicences.forWork(w).getFirst().value()).isEqualTo("value a");
    assertThat(workLicences.replace(w, "CROSSREF", List.of(a, c), t)).isEqualTo(4); // 2 deleted, 2 inserted
    assertThat(workLicences.forWork(w)).extracting(WorkLicence::valueId).containsExactly(a, c);
    assertThat(workLicences.replace(w, "OPENALEX", List.of(a), t)).isEqualTo(1);
    assertThat(workLicences.forWork(w)).hasSize(3);
    assertThat(workLicences.replace(w, "CROSSREF", List.of(), t)).isEqualTo(2);
    assertThat(workLicences.forWork(w)).hasSize(1);
  }

  @Test
  void worksWithValuePagesById() {
    long w1 = work();
    long w2 = work();
    long w3 = work();
    int a = values.idFor("paged value");
    Instant t = Instant.now();
    for (long w : List.of(w1, w2, w3)) workLicences.replace(w, "CROSSREF", List.of(a), t);
    assertThat(workLicences.worksWithValue(a, 0, 2)).containsExactly(w1, w2);
    assertThat(workLicences.worksWithValue(a, w2, 2)).containsExactly(w3);
  }

  @Test
  void moveWorkKeepsTheTargetsLayers() {
    long from = work();
    long to = work();
    int a = values.idFor("move a");
    int b = values.idFor("move b");
    Instant t = Instant.now();
    workLicences.replace(from, "CROSSREF", List.of(a), t);
    workLicences.replace(from, "OAI", List.of(a), t);
    workLicences.replace(to, "CROSSREF", List.of(b), t);
    workLicences.moveWork(from, to);
    assertThat(workLicences.forWork(from)).isEmpty();
    assertThat(workLicences.forWork(to)).extracting(r -> r.layer() + ":" + r.value())
        .containsExactlyInAnyOrder("CROSSREF:move b", "OAI:move a");
  }

  @Test
  void migratedPages() {
    LicencePage resar = pages.get("resar.elpub.ru/jour/about/editorialpolicies");
    assertThat(resar.code()).isEqualTo("cc-by");
    assertThat(resar.state()).isEqualTo("ACTIVE");
    assertThat(resar.readUrl()).isEqualTo("https://resar.elpub.ru/jour/about/editorialPolicies#openAccessPolicy");
    assertThat(pages.get("atr.vsu.edu.ph/open-access").readUrl())
        .isEqualTo("https://atr.vsu.edu.ph/index.php/ATR/open-access");
    assertThat(pages.get("kamniro.elpub.ru/jour/about/editorialpolicies").code()).isEqualTo("boai");
    List<LicencePage> all = pages.all();
    assertThat(all).hasSize(18).allMatch(p -> p.policyHash() == null && "ACTIVE".equals(p.state()));
    assertThat(pages.events("resar.elpub.ru/jour/about/editorialpolicies")).singleElement()
        .satisfies(e -> {
          assertThat(e.action()).isEqualTo("CREATED");
          assertThat(e.actor()).isEqualTo("licence-pages.tsv");
          assertThat(e.newCode()).isEqualTo("cc-by");
        });
    jdbc.update("INSERT INTO admin_notice (kind, dedup_key, subject, body) VALUES ('LICENCE_PAGE_CHANGED', 'k-'"
        + " || gen_random_uuid(), 's', 'b')");
  }

  @Test
  void pageLifecycle() {
    String key = "journal.test/jour/about/editorialpolicies";
    Instant t = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    pages.upsert(new LicencePage(key, "boai", "ACTIVE", "https://journal.test/jour/about/editorialPolicies", null,
        "policy text", "h1", "note", "0000-0001", t, t, null, null, null, null, null, null));
    pages.addEvent(new LicencePageEvent(null, key, t, "0000-0001", "CREATED", null, "boai", "h1", null));
    assertThat(pages.recordCheck(key, t, "CHANGED", "new text", "h2", null)).isEqualTo(1);
    assertThat(pages.suspend(key, t)).isEqualTo(1);
    LicencePage s = pages.get(key);
    assertThat(s.state()).isEqualTo("SUSPENDED");
    assertThat(s.lastCheckHash()).isEqualTo("h2");
    assertThat(s.suspendedAt()).isEqualTo(t);
    assertThat(pages.confirm(key, "new text", "h2", "0000-0002", t.plusSeconds(1))).isEqualTo(1);
    LicencePage c = pages.get(key);
    assertThat(c.state()).isEqualTo("ACTIVE");
    assertThat(c.policyHash()).isEqualTo("h2");
    assertThat(c.policyText()).isEqualTo("new text");
    assertThat(c.confirmedBy()).isEqualTo("0000-0002");
    assertThat(c.suspendedAt()).isNull();
    assertThat(pages.events(key)).extracting(LicencePageEvent::action).containsExactly("CREATED");
    assertThat(pages.delete(key)).isEqualTo(1);
    assertThat(pages.get(key)).isNull();
    assertThat(pages.events(key)).hasSize(1);
  }

  @Test
  void readLifecycle() {
    long id = reads.create("https://journal.test/policy", "#oa", "token");
    LicencePageRead r = reads.get(id);
    assertThat(r.state()).isEqualTo("QUEUED");
    assertThat(r.selector()).isEqualTo("#oa");
    assertThat(reads.start(id)).isEqualTo(1);
    assertThat(reads.get(id).state()).isEqualTo("RUNNING");
    Instant t = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    assertThat(reads.finish(id, "DONE", null, "https://journal.test/policy/", "text", "hash", t)).isEqualTo(1);
    LicencePageRead d = reads.get(id);
    assertThat(d.state()).isEqualTo("DONE");
    assertThat(d.finalUrl()).isEqualTo("https://journal.test/policy/");
    assertThat(d.finished()).isEqualTo(t);
    jdbc.update("UPDATE licence_page_read SET created = now() - interval '40 days' WHERE id = ?", id);
    assertThat(reads.purgeBefore(Instant.now().minus(30, ChronoUnit.DAYS))).isEqualTo(1);
    assertThat(reads.get(id)).isNull();
  }
}
