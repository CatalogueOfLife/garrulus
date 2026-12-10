package org.catalogueoflife.garrulus.store.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class SourceAliasMapperIT extends AbstractPostgresIT {

  @Autowired SourceAliasMapper aliases;
  @Autowired SourceMapper sources;
  @Autowired JdbcTemplate jdbc;

  private long journal(String title) {
    return jdbc.queryForObject("INSERT INTO source (title, origin) VALUES (?, 'MANUAL') RETURNING id", Long.class, title);
  }

  @Test
  void addIsIdempotentAndRepointsAnExistingAlias() {
    long a = journal("Alias A");
    long b = journal("Alias B");
    assertThat(aliases.add("S-al-1", a)).isEqualTo(1);
    assertThat(aliases.add("S-al-1", a)).isEqualTo(1);
    assertThat(aliases.forSource(a)).containsExactly("S-al-1");
    aliases.add("S-al-1", b);
    assertThat(aliases.forSource(a)).isEmpty();
    assertThat(aliases.forSource(b)).containsExactly("S-al-1");
  }

  @Test
  void forSourceIsSortedAndForSourcesAndAllListThem() {
    long a = journal("Alias sorted A");
    long b = journal("Alias sorted B");
    aliases.add("S-al-z", a);
    aliases.add("S-al-y", a);
    aliases.add("S-al-x", b);
    assertThat(aliases.forSource(a)).containsExactly("S-al-y", "S-al-z");
    assertThat(aliases.forSources(List.of(a, b))).containsExactlyInAnyOrder(new OpenalexAlias("S-al-z", a),
        new OpenalexAlias("S-al-y", a), new OpenalexAlias("S-al-x", b));
    assertThat(aliases.forSources(List.of(b))).containsExactly(new OpenalexAlias("S-al-x", b));
    assertThat(aliases.all()).contains(new OpenalexAlias("S-al-x", b), new OpenalexAlias("S-al-y", a));
  }

  @Test
  void findByOpenalexIdReadsAnAlias() {
    long id = journal("Alias holder");
    aliases.add("S-al-find", id);
    assertThat(sources.findByOpenalexId("S-al-find").id()).isEqualTo(id);
    assertThat(sources.findByOpenalexId("S-al-none")).isNull();
  }

  @Test
  void aliasesMoveWithTheirJournal() {
    long from = journal("Alias from");
    long to = journal("Alias to");
    aliases.add("S-al-move", from);
    aliases.add("S-al-move2", from);
    aliases.add("S-al-keep", to);
    assertThat(aliases.moveAll(from, to)).isEqualTo(2);
    assertThat(aliases.forSource(from)).isEmpty();
    assertThat(aliases.forSource(to)).containsExactly("S-al-keep", "S-al-move", "S-al-move2");
  }

  @Test
  void aliasDeletedWithItsJournal() {
    long id = journal("Alias doomed");
    aliases.add("S-al-gone", id);
    jdbc.update("DELETE FROM source WHERE id = ?", id);
    assertThat(aliases.all()).extracting(OpenalexAlias::openalexId).doesNotContain("S-al-gone");
  }
}
