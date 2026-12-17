package org.catalogueoflife.garrulus.indexer.licence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.store.licence.LicencePageMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LicencePagesIT extends AbstractPostgresIT {

  @Autowired LicencePageMapper mapper;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void restore() {
    jdbc.update("DELETE FROM licence_page WHERE page_key = 'pagesit.elpub.ru/jour/about/editorialpolicies'");
    LicencePolicy.setPages(Map.of());
  }

  @Test
  void theMigratedElpubPagesAreReadAtTheirPolicySection() throws Exception {
    // V34's rows (read from the migration: other ITs empty the table)
    String sql;
    try (var in = getClass().getResourceAsStream("/db/migration/V34__licence_values_and_pages.sql")) {
      sql = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }
    var m = java.util.regex.Pattern.compile("'(https://[^']*/jour/about/editorialPolicies[^']*)'").matcher(sql);
    int n = 0;
    while (m.find()) {
      assertThat(m.group(1)).endsWith("/jour/about/editorialPolicies#openAccessPolicy");
      n++;
    }
    assertThat(n).isGreaterThan(10);
  }

  @Test
  void reloadReadsTheTable() {
    jdbc.update("INSERT INTO licence_page (page_key, code, read_url, policy_text) VALUES "
        + "('pagesit.elpub.ru/jour/about/editorialpolicies', 'cc-by', 'https://pagesit.elpub.ru/', 'policy')");
    LicencePages pages = new LicencePages(mapper);
    pages.reload();
    assertThat(LicencePolicy.urlCode("https://pagesit.elpub.ru/jour/about/editorialPolicies#openAccessPolicy"))
        .isEqualTo("cc-by");
    jdbc.update("UPDATE licence_page SET state = 'SUSPENDED' WHERE page_key = 'pagesit.elpub.ru/jour/about/editorialpolicies'");
    pages.reload();
    assertThat(LicencePolicy.urlCode("https://pagesit.elpub.ru/jour/about/editorialPolicies")).isNull();
    assertThat(LicencePolicy.suspendedPage("https://pagesit.elpub.ru/jour/about/editorialPolicies")).isTrue();
  }
}
