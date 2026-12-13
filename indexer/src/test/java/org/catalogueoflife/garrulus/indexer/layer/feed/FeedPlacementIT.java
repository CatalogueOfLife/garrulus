package org.catalogueoflife.garrulus.indexer.layer.feed;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedPlacement.Placement;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Where a publisher feed's item lands: by ISSN first, then by the journal's name. Synthetic journals throughout. */
class FeedPlacementIT extends AbstractPostgresIT {

  // valid ISSNs (check digit): Zootaxa, Zootaxa e, two invented-use ones
  private static final String ZOO = "1175-5326";
  private static final String ZOO_E = "1175-5334";
  private static final String OTHER = "0140-6736";
  private static final String STRANGER = "1234-5679";

  @Autowired SourceMapper sources;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM source");
  }

  private long source(String title, String issnL, String issns, String tier, String status, boolean active,
      boolean onboarded) {
    return jdbc.queryForObject("INSERT INTO source (issn_l, issns, title, tier, origin, active, publication_status, "
        + "onboarded_at) VALUES (?, string_to_array(?, ',')::text[], ?, ?, 'MANUAL', ?, ?, "
        + "CASE WHEN ? THEN now() END) RETURNING id", Long.class, issnL, issns, title, tier, active, status,
        onboarded);
  }

  private long followed(String title, String issnL, String issns) {
    return source(title, issnL, issns, "FOLLOWED", "ACTIVE", true, true);
  }

  private static FeedItem item(String journal, String... issns) {
    return new FeedItem("A title", null, null, List.of(), null, null, List.of(issns), journal, null, null, null, null,
        List.of(), List.of(), null, List.of());
  }

  private Placement place(FeedItem item) {
    return FeedPlacement.forRun(sources).place(item);
  }

  @Test
  void issnPlacesOnFollowedJournal() {
    long id = followed("Zootaxa", ZOO, ZOO + "," + ZOO_E);
    assertThat(place(item(null, ZOO_E))).isEqualTo(new FeedPlacement.Placed(id));
    assertThat(place(item("Whatever else", ZOO))).isEqualTo(new FeedPlacement.Placed(id));
  }

  @Test
  void issnLOfFollowedJournalPlaces() {
    long id = followed("Zootaxa", ZOO, "");
    assertThat(place(item(null, ZOO))).isEqualTo(new FeedPlacement.Placed(id));
  }

  @Test
  void issnOfUnfollowedJournalIsNotFollowed() {
    long candidate = source("Candidate Journal", "0028-0836", "0028-0836", "CANDIDATE", "ACTIVE", true, false);
    long excluded = source("Excluded Journal", "0036-8075", "0036-8075", "EXCLUDED", "ACTIVE", true, true);
    long ceased = source("Ceased Journal", "1476-4687", "1476-4687", "FOLLOWED", "CEASED", true, true);
    long inactive = source("Inactive Journal", "1095-9203", "1095-9203", "FOLLOWED", "ACTIVE", false, true);
    long notOnboarded = source("Fresh Journal", "0378-5955", "0378-5955", "FOLLOWED", "ACTIVE", true, false);
    followed("Zootaxa", ZOO, ZOO);
    assertThat(place(item("Zootaxa", "0028-0836"))).isEqualTo(new FeedPlacement.NotFollowed(candidate));
    assertThat(place(item(null, "0036-8075"))).isEqualTo(new FeedPlacement.NotFollowed(excluded));
    assertThat(place(item(null, "1476-4687"))).isEqualTo(new FeedPlacement.NotFollowed(ceased));
    assertThat(place(item(null, "1095-9203"))).isEqualTo(new FeedPlacement.NotFollowed(inactive));
    assertThat(place(item(null, "0378-5955"))).isEqualTo(new FeedPlacement.NotFollowed(notOnboarded));
  }

  @Test
  void issnsOfTwoJournalsAreAmbiguous() {
    long a = followed("Journal A", "0028-0836", "0028-0836");
    long b = followed("Journal B", "0036-8075", "0036-8075");
    assertThat(place(item(null, "0036-8075", "0028-0836"))).isEqualTo(new FeedPlacement.Ambiguous(List.of(a, b)));
  }

  @Test
  void issnWinsOverName() {
    long a = followed("Journal A", "0028-0836", "0028-0836");
    followed("Journal B", "0036-8075", "0036-8075");
    assertThat(place(item("Journal B", "0028-0836"))).isEqualTo(new FeedPlacement.Placed(a));
  }

  @Test
  void nameOfFollowedJournalPlaces() {
    long id = followed("The Zootaxa Letters", null, "");
    assertThat(place(item("zootaxa letters"))).isEqualTo(new FeedPlacement.Placed(id));
  }

  @Test
  void nameInCitationFormPlaces() {
    long id = followed("Zootaxa", ZOO, ZOO);
    followed("Zoosystema", OTHER, OTHER);
    assertThat(place(item("Zootaxa 5612 (1): 1–20"))).isEqualTo(new FeedPlacement.Placed(id));
  }

  @Test
  void nameOfTwoFollowedJournalsIsAmbiguous() {
    long a = followed("Examples", "0028-0836", "0028-0836");
    long b = followed("Examples", "0036-8075", "0036-8075");
    assertThat(place(item("Examples"))).isEqualTo(new FeedPlacement.Ambiguous(List.of(a, b)));
    assertThat(place(item("Examples 4: e12"))).isEqualTo(new FeedPlacement.Ambiguous(List.of(a, b)));
  }

  @Test
  void theLongestCitedTitleWins() {
    long base = followed("Raffles Bulletin of Zoology", "0028-0836", "0028-0836");
    long supplement = followed("Raffles Bulletin of Zoology Supplement", "0036-8075", "0036-8075");
    assertThat(place(item("Raffles Bulletin of Zoology. Supplement 38: 1"))).isEqualTo(new FeedPlacement.Placed(supplement));
    // the shorter title alone still places on the shorter journal
    assertThat(place(item("Raffles Bulletin of Zoology 70: 1"))).isEqualTo(new FeedPlacement.Placed(base));
  }

  @Test
  void twoJournalsAtTheLongestCitedTitleAreAmbiguous() {
    followed("Raffles Bulletin of Zoology", "0028-0836", "0028-0836");
    long a = followed("Raffles Bulletin of Zoology Supplement", "0036-8075", "0036-8075");
    long b = followed("Raffles Bulletin of Zoology Supplement", "1476-4687", "1476-4687");
    assertThat(place(item("Raffles Bulletin of Zoology. Supplement 38: 1")))
        .isEqualTo(new FeedPlacement.Ambiguous(List.of(a, b)));
  }

  @Test
  void issnsHeldByOneFollowedAndOneUnfollowedJournalPlaceOnTheFollowed() {
    long candidate = source("Zootaxa (old)", "0028-0836", ZOO + ",0028-0836", "CANDIDATE", "ACTIVE", true, false);
    long followed = followed("Zootaxa", ZOO, ZOO);
    assertThat(place(item(null, ZOO, "0028-0836"))).isEqualTo(new FeedPlacement.Placed(followed));
    // none of the holders followed: the lowest id, so the answer does not depend on the order of the lookup
    jdbc.update("UPDATE source SET tier = 'EXCLUDED' WHERE id = ?", followed);
    assertThat(place(item(null, "0028-0836", ZOO))).isEqualTo(new FeedPlacement.NotFollowed(candidate));
  }

  @Test
  void nameOfUnfollowedJournalWithoutIssnIsUnknown() {
    source("Candidate Journal", "0028-0836", "0028-0836", "CANDIDATE", "ACTIVE", true, false);
    assertThat(place(item("Candidate Journal")))
        .isEqualTo(new FeedPlacement.Unknown("candidate journal", "Candidate Journal", null));
  }

  @Test
  void unknownIssnAndNameIsUnknown() {
    followed("Zootaxa", ZOO, ZOO);
    assertThat(place(item("Some Other Journal", STRANGER)))
        .isEqualTo(new FeedPlacement.Unknown("some other journal", "Some Other Journal", STRANGER));
  }

  @Test
  void unknownIssnWithoutNameKeysOnTheIssn() {
    assertThat(place(item(null, STRANGER, ZOO)))
        .isEqualTo(new FeedPlacement.Unknown(STRANGER, null, STRANGER));
    assertThat(place(item("183", STRANGER))).isEqualTo(new FeedPlacement.Unknown(STRANGER, "183", STRANGER));
  }

  @Test
  void itemWithNeitherIsUnplaceable() {
    followed("Zootaxa", ZOO, ZOO);
    assertThat(place(item(null))).isInstanceOf(FeedPlacement.Unplaceable.class);
    assertThat(place(item("  "))).isInstanceOf(FeedPlacement.Unplaceable.class);
    assertThat(place(item("183"))).isInstanceOf(FeedPlacement.Unplaceable.class);
  }

  @Test
  void aLongerJournalTitleWinsOverTheShorterOneItStartsWith() {
    long shorter = followed("Journal of Biodiversity", "0028-0836", "0028-0836");
    long longer = followed("Journal of Biodiversity and Conservation", "0036-8075", "0036-8075");
    assertThat(place(item("Journal of Biodiversity and Conservation 5: 1")))
        .isEqualTo(new FeedPlacement.Placed(longer));
    assertThat(place(item("Journal of Biodiversity 5: 1"))).isEqualTo(new FeedPlacement.Placed(shorter));
    assertThat(place(item("Journal of Biodiversity"))).isEqualTo(new FeedPlacement.Placed(shorter));
  }

  @Test
  void anUnknownJournalInCitationFormKeysOnItsTitle() {
    Placement a = place(item("Some Journal 5612 (1): 1–20"));
    Placement b = place(item("Some Journal 5613 (2): 3–9"));
    assertThat(a).isEqualTo(new FeedPlacement.Unknown("some journal", "Some Journal", null));
    assertThat(b).isEqualTo(a);
  }

  @Test
  void theSamePlacementIsComputedOnceInARun() {
    long id = followed("Zootaxa", ZOO, ZOO);
    FeedPlacement run = FeedPlacement.forRun(sources);
    FeedItem first = item("Zootaxa 5612 (1): 1", ZOO);
    assertThat(run.place(first)).isEqualTo(new FeedPlacement.Placed(id));
    jdbc.update("DELETE FROM source");
    assertThat(run.place(item("Zootaxa 5612 (1): 1", ZOO))).isEqualTo(new FeedPlacement.Placed(id));
  }
}
