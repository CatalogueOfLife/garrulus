package org.catalogueoflife.garrulus.indexer.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.source.OpenalexAlias;
import org.catalogueoflife.garrulus.store.source.Source;
import org.junit.jupiter.api.Test;

class OpenalexSourceIdsTest {

  private static Source source(long id, String openalexId) {
    return new Source(id, openalexId, null, List.of(), "Journal " + id, null, null, null, null, "FOLLOWED", "MANUAL", null,
        true, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
  }

  @Test
  void mapsOwnIdsAndAliases() {
    List<Source> sources = List.of(source(1, "S1"), source(2, null), source(3, "S3"));
    List<OpenalexAlias> aliases = List.of(new OpenalexAlias("S11", 1), new OpenalexAlias("S12", 1),
        new OpenalexAlias("S30", 3), new OpenalexAlias("S99", 9)); // S99 belongs to a journal that is not listed

    Map<String, Long> map = OpenalexSourceIds.map(sources, aliases);

    assertThat(map).containsExactly(Map.entry("S1", 1L), Map.entry("S11", 1L), Map.entry("S12", 1L),
        Map.entry("S3", 3L), Map.entry("S30", 3L));
  }

  @Test
  void idsAreTheOwnIdThenTheAliasesOfThatJournalOnly() {
    List<OpenalexAlias> aliases = List.of(new OpenalexAlias("S11", 1), new OpenalexAlias("S30", 3),
        new OpenalexAlias("S12", 1));
    assertThat(OpenalexSourceIds.ids(source(1, "S1"), aliases)).containsExactly("S1", "S11", "S12");
    assertThat(OpenalexSourceIds.ids(source(2, null), aliases)).isEmpty();
    assertThat(OpenalexSourceIds.ids(source(3, null), aliases)).containsExactly("S30");
  }
}
