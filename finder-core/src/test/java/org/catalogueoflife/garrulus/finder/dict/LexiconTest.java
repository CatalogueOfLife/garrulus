package org.catalogueoflife.garrulus.finder.dict;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LexiconTest {
  private static final String TSV = "col:ID\tcol:authorship\tcol:combinationAuthorship\tcol:basionymAuthorship\n"
      + "1\tSmith & Jones, 1900\t\t\n"
      + "2\tSmith, 1901\t\t\n"
      + "3\tde Candolle\t\t\n"
      + "4\t\tde Candolle\t\n"
      + "5\t\t\tJones\n"
      + "6\tL.\tBenth.\tOnce\n";

  @Test
  void surnamesSeenTwiceWithoutParticlesAndInitials() throws IOException {
    Set<String> s = LexiconBuilder.surnamesFromNameUsage(new StringReader(TSV));
    assertThat(s).containsExactlyInAnyOrder("Smith", "Jones", "Candolle");
  }

  @Test
  void colGeneraAndUninomialsAreNeverSurnamesNorPlaces(@TempDir Path dir) throws IOException {
    String tsv = "col:ID\tcol:status\tcol:rank\tcol:uninomial\tcol:genericName\tcol:authorship\n"
        + "1\taccepted\tgenus\tRana\t\tSmith, 1900\n"
        + "2\taccepted\tspecies\t\tRana\tRana & Smith\n"
        + "3\tprovisionally accepted\tfamily\tRanidae\t\tRana\n"
        + "4\taccepted\tgenus\tUrsus\t\tLinnaeus\n"
        + "5\tsynonym\tspecies\t\tGermany\tLinnaeus & Smith\n"
        + "6\tsynonym\tgenus\tLinnaeus\t\tPickering, 1861\n";
    LexiconBuilder.Words w = LexiconBuilder.fromNameUsage(new StringReader(tsv));
    assertThat(w.names()).contains("Rana", "Ranidae", "Ursus")
        .as("a generic name without a row of its own (Germany basifasciata), a synonym genus (Linnaeus Pickering)")
        .doesNotContain("Germany", "Linnaeus");
    assertThat(w.surnames()).as("authors seen twice").containsExactlyInAnyOrder("Smith", "Linnaeus");
    Files.writeString(dir.resolve("countryInfo.txt"), "NA\tNAM\t516\tWA\tUrsus\tX\nNA\tNAM\t516\tWA\tNamibia\tX\n");
    assertThat(LexiconBuilder.withoutNames(LexiconBuilder.placesFromGeoNames(dir), w.names())).containsExactly("Namibia");
  }

  @Test
  void singleWordPlacesFromGeoNames(@TempDir Path dir) throws IOException {
    // cities1000: geonameid, name, asciiname, alternatenames, ...
    Files.writeString(dir.resolve("cities1000.txt"), "1\tMurcia\tMurcia\tMursia\n2\tNew York\tNew York\t\n3\tSão Paulo\tSao Paulo\t\n");
    Files.writeString(dir.resolve("admin1CodesASCII.txt"), "CN.24\tYunnan\tYunnan\t1785694\n");
    Files.writeString(dir.resolve("admin2Codes.txt"), "AU.08.123\tPilbara\tPilbara\t42\n");
    Files.writeString(dir.resolve("countryInfo.txt"), "#ISO\tISO3\tISO-Numeric\tfips\tCountry\n"
        + "NA\tNAM\t516\tWA\tNamibia\tWindhoek\n");
    Set<String> p = LexiconBuilder.placesFromGeoNames(dir);
    assertThat(p).contains("Murcia", "Yunnan", "Pilbara", "Namibia").doesNotContain("New York", "New", "Mursia");
  }

  @Test
  void roundTrip() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    LexiconBuilder.write(Set.of("Smith", "Sander"), Set.of("Murcia", "Namibia"), out);
    Lexicon l = Lexicon.read(new ByteArrayInputStream(out.toByteArray()));
    assertThat(l.isSurname("Sander")).isTrue();
    assertThat(l.isSurname("Carabus")).isFalse();
    assertThat(l.isPlace("Namibia")).isTrue();
    assertThat(l.isPlace("Sander")).isFalse();
    assertThat(Lexicon.EMPTY.isSurname("Sander")).isFalse();
  }

  @Test
  void aMissingOrDamagedResourceFailsWithItsName() {
    assertThatThrownBy(() -> Lexicon.load("lexicon-nope")).isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("lexicon-nope");
    assertThatThrownBy(() -> Lexicon.read(new ByteArrayInputStream("JUNKJUNK".getBytes(StandardCharsets.US_ASCII))))
        .isInstanceOf(IOException.class);
  }

  @Test
  void theDefaultResourceLoads() {
    Lexicon l = Lexicon.load("lexicon-v2");
    assertThat(List.of(l.isPlace("Yunnan"), l.isPlace("Germany"))).containsOnly(true);
    assertThat(l.isSurname("Linnaeus")).isTrue();
    // COL genera (Namibia is one too) are never in it, even when they are also surnames or places
    assertThat(List.of(l.isPlace("Carabus"), l.isSurname("Carabus"), l.isSurname("Rana"), l.isPlace("Rana"), l.isSurname("Rosa"),
        l.isPlace("Ursus"), l.isSurname("Felis"), l.isPlace("Namibia"))).containsOnly(false);
  }
}
