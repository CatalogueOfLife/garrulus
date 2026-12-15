package org.catalogueoflife.garrulus.search.doc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.catalogueoflife.garrulus.search.test.AbstractSearchIT;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class WorkDocLoaderIT extends AbstractSearchIT {

  @Autowired JdbcTemplate jdbc;
  @Autowired WorkDocLoader loader;
  @Autowired SearchDocMapper mapper;

  private static final String JATS = "<jats:p>Two new <italic>species</italic> of CO<sub>2</sub> fixers &amp; more.</jats:p>"
      + "<jats:p>Second paragraph.</jats:p>";

  @Test
  void buildsTheDocumentOfAListedWork() {
    long work = DocFixtures.work(jdbc, "INDEXED", "A title", "An English title", JATS, "plain abstract");
    long unlisted = DocFixtures.work(jdbc, "MATCHED", "Not listed", null, null, null);
    long titleName = DocFixtures.nameString(jdbc, "BINOMIAL");
    long abstractName = DocFixtures.nameString(jdbc, "BINOMIAL");
    long headingName = DocFixtures.nameString(jdbc, "UNINOMIAL");
    long refName = DocFixtures.nameString(jdbc, "BINOMIAL");
    DocFixtures.workName(jdbc, work, titleName, 3, true, false, false, false, true, "{SP_NOV}");
    DocFixtures.workName(jdbc, work, abstractName, 0, false, true, false, false, false, "{}");
    DocFixtures.workName(jdbc, work, headingName, 0, false, false, true, false, false, "{}");
    DocFixtures.workName(jdbc, work, refName, 2, false, false, false, true, false, "{}");
    DocFixtures.workName(jdbc, unlisted, titleName, 1, true, false, false, false, true, "{}");
    DocFixtures.mention(jdbc, work, titleName, "SP_NOV");
    DocFixtures.mention(jdbc, work, titleName, "SP_NOV");
    DocFixtures.mention(jdbc, work, abstractName, null);
    // an act type cited in the references counts too: the act filters read all mentions
    DocFixtures.mention(jdbc, work, refName, "COMB_NOV", "REFERENCE");
    DocFixtures.identifier(jdbc, work, "DOI", "10.1/x");
    DocFixtures.identifier(jdbc, work, "ZENODO", "77");
    jdbc.update("UPDATE work SET has_acts = true, has_names = true WHERE id = ?", work);

    Map<Long, WorkDoc> docs = loader.load(java.util.List.of(work, unlisted, 999_999_999L));

    assertThat(docs).containsOnlyKeys(work);
    WorkDoc doc = docs.get(work);
    assertThat(doc.id()).isEqualTo(work);
    assertThat(doc.source()).isNull();
    assertThat(doc.year()).isEqualTo(2031);
    assertThat(doc.publicationDate()).isEqualTo(LocalDate.of(2031, 3, 4));
    // dated ahead: the list date is the day the work was first seen
    assertThat(doc.listDate()).isEqualTo(LocalDate.of(2026, 12, 1));
    assertThat(doc.listDate()).isEqualTo(jdbc.queryForObject(
        "SELECT work_list_date(publication_date, first_seen_at) FROM work WHERE id = ?", LocalDate.class, work));
    assertThat(doc.firstSeen()).isEqualTo(Instant.parse("2026-12-01T10:00:00Z"));
    assertThat(doc.feedDate()).isEqualTo(doc.firstSeen());
    assertThat(doc.codes()).containsExactly("ICZN");
    assertThat(doc.taxgroups()).containsExactly("Insecta");
    assertThat(doc.hasActs()).isTrue();
    assertThat(doc.hasNames()).isTrue();
    assertThat(doc.language()).isNull();
    assertThat(doc.identifiers()).containsExactlyInAnyOrder("DOI:10.1/x", "ZENODO:77");
    assertThat(doc.actTypes()).containsExactly("COMB_NOV", "SP_NOV");

    assertThat(doc.refNames()).containsExactly(Long.toString(refName));
    assertThat(doc.names()).extracting(WorkDocNames::name)
        .containsExactly(Long.toString(titleName), Long.toString(abstractName), Long.toString(headingName));
    WorkDocNames title = doc.names().get(0);
    assertThat(title.main()).isTrue();
    assertThat(title.title()).isTrue();
    assertThat(title.abstract_()).isFalse();
    assertThat(title.body()).isTrue();
    assertThat(title.species()).isTrue();
    assertThat(title.acts()).containsExactly("SP_NOV");
    assertThat(title.path()).containsExactly("t1", "t2");
    assertThat(title.group()).isEqualTo("Insecta");
    WorkDocNames abstractOnly = doc.names().get(1);
    assertThat(abstractOnly.abstract_()).isTrue();
    assertThat(abstractOnly.body()).isFalse();
    assertThat(abstractOnly.main()).isFalse();
    assertThat(abstractOnly.acts()).isEmpty();
    WorkDocNames heading = doc.names().get(2);
    assertThat(heading.body()).as("a heading counts as body although body_count is 0").isTrue();
    assertThat(heading.species()).isFalse();
  }

  @Test
  void textIsTheSourceOfTheFtsColumn() {
    long jats = DocFixtures.work(jdbc, "INDEXED", "A title", "An English title", JATS, "plain abstract");
    long plain = DocFixtures.work(jdbc, "NOTIFIED", "Only a title", null, null, "plain <b>abstract</b>");
    long none = DocFixtures.work(jdbc, "INDEXED", "Nothing else", null, "   ", null);
    Map<Long, WorkDoc> docs = loader.load(java.util.List.of(jats, plain, none));
    for (long id : new long[] {jats, plain, none}) {
      Boolean same = jdbc.queryForObject("SELECT to_tsvector('simple', ?) = fts FROM work WHERE id = ?", Boolean.class,
          docs.get(id).text(), id);
      assertThat(same).as("fts of work " + id + " for text '" + docs.get(id).text() + "'").isTrue();
    }
    assertThat(docs.get(jats).text()).contains("CO2 fixers").doesNotContain("<").doesNotContain("plain abstract");
  }

  @Test
  void feedDateIsTheFirstIndexingWhenThereIsOne() {
    long id = DocFixtures.work(jdbc, "INDEXED", "t", null, null, null);
    jdbc.update("UPDATE work SET first_indexed_at = '2026-12-05 08:30:00+00' WHERE id = ?", id);
    assertThat(loader.load(java.util.List.of(id)).get(id).feedDate()).isEqualTo(Instant.parse("2026-12-05T08:30:00Z"));
  }

  @Test
  void listedIdsAndJournalFacts() {
    long a = DocFixtures.work(jdbc, "INDEXED", "a", null, null, null);
    DocFixtures.work(jdbc, "DISCOVERED", "b", null, null, null);
    long c = DocFixtures.work(jdbc, "NOTIFIED", "c", null, null, null);
    assertThat(mapper.listedIdsAfter(a - 1, 1000)).contains(a, c).doesNotContain(a + 1);
    assertThat(mapper.listedIdsAfter(a, 1)).hasSize(1);
    assertThat(mapper.maxListedId()).isGreaterThanOrEqualTo(c);
    long followed = jdbc.queryForObject("INSERT INTO source (title, origin, tier, level, subfields, oa_model, country) "
        + "VALUES ('J', 'MANUAL', 'FOLLOWED', 'SPECIES', '{1105}', 'GOLD', 'DE') RETURNING id", Long.class);
    assertThat(mapper.journalFacts()).anySatisfy(f -> {
      assertThat(f.id()).isEqualTo(followed);
      assertThat(f.level()).isEqualTo("SPECIES");
      assertThat(f.subfields()).containsExactly("1105");
      assertThat(f.oaModel()).isEqualTo("GOLD");
      assertThat(f.country()).isEqualTo("DE");
    });
  }

  @Test
  void journalFactsHoldFollowedJournalsAndThoseWithAListedWork() {
    long followed = source("FOLLOWED");
    long candidateListed = source("CANDIDATE");
    long excludedNotified = source("EXCLUDED");
    long candidateUnlisted = source("CANDIDATE");
    long candidateEmpty = source("CANDIDATE");
    jdbc.update("UPDATE work SET source_id = ? WHERE id = ?", candidateListed,
        DocFixtures.work(jdbc, "INDEXED", "a", null, null, null));
    jdbc.update("UPDATE work SET source_id = ? WHERE id = ?", excludedNotified,
        DocFixtures.work(jdbc, "NOTIFIED", "b", null, null, null));
    jdbc.update("UPDATE work SET source_id = ? WHERE id = ?", candidateUnlisted,
        DocFixtures.work(jdbc, "MATCHED", "c", null, null, null));

    // the journals a listed work can be of, and every followed one: not the registry's thousands of candidates
    assertThat(mapper.journalFacts()).extracting(f -> f.id())
        .contains(followed, candidateListed, excludedNotified)
        .doesNotContain(candidateUnlisted, candidateEmpty);
  }

  private long source(String tier) {
    return jdbc.queryForObject("INSERT INTO source (title, origin, tier) VALUES ('J', 'MANUAL', ?) RETURNING id",
        Long.class, tier);
  }
}
