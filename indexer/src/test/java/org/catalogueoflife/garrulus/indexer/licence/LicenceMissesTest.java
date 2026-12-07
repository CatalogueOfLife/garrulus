package org.catalogueoflife.garrulus.indexer.licence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LicenceMissesTest {

  @BeforeEach
  void reset() {
    LicenceMisses.reset();
  }

  @Test
  void valuesAreCleanedAndCopyrightStatementsAreOne() {
    assertThat(LicenceMisses.clean("  https://www.elsevier.com/tdm/userlicense/1.0/ ")).isEqualTo(
        "https://www.elsevier.com/tdm/userlicense/1.0/");
    assertThat(LicenceMisses.clean("All rights\n   reserved")).isEqualTo("All rights reserved");
    assertThat(LicenceMisses.clean("Copyright (c) 2013 Daniel Leduc")).isEqualTo(LicenceMisses.COPYRIGHT);
    assertThat(LicenceMisses.clean("© The Authors 2024")).isEqualTo(LicenceMisses.COPYRIGHT);
    assertThat(LicenceMisses.clean("(c) 2020 Magnolia Press")).isEqualTo(LicenceMisses.COPYRIGHT);
    assertThat(LicenceMisses.clean("Derechos de autor 2026 Revista Mexicana de Biodiversidad")).isEqualTo(LicenceMisses.COPYRIGHT);
    assertThat(LicenceMisses.clean("Авторське право (c) 2021 Zoodiversity")).isEqualTo(LicenceMisses.COPYRIGHT);
    assertThat(LicenceMisses.clean("АВТОРСКОЕ ПРАВО 2020 А. Б.")).isEqualTo(LicenceMisses.COPYRIGHT);
    assertThat(LicenceMisses.clean("Direitos autorais 2024 Revista")).isEqualTo(LicenceMisses.COPYRIGHT);
    assertThat(LicenceMisses.clean("Droits d'auteur 2023 Auteurs")).isEqualTo(LicenceMisses.COPYRIGHT);
    assertThat(LicenceMisses.clean("Copyrighted work")).isEqualTo("Copyrighted work");
    assertThat(LicenceMisses.clean("info:eu-repo/semantics/openAccess")).isNull();
    assertThat(LicenceMisses.clean("   ")).isNull();
    assertThat(LicenceMisses.clean(null)).isNull();
    assertThat(LicenceMisses.clean("x".repeat(400))).hasSize(LicenceMisses.MAX_LENGTH);
  }

  @Test
  void notesAreCountedPerOriginAndValueWithTheFirstExample() {
    LicenceMisses.note(LicenceMisses.CROSSREF, "http://doi.wiley.com/10.1002/tdm_license_1.1", "10.1/a");
    LicenceMisses.note(LicenceMisses.CROSSREF, "http://doi.wiley.com/10.1002/tdm_license_1.1", "10.1/b");
    LicenceMisses.noteAll(LicenceMisses.OAI, List.of("Copyright (c) 2012 A", "Copyright (c) 2013 B",
        "info:eu-repo/semantics/openAccess"), "oai:x:1");
    var drained = LicenceMisses.drain();
    assertThat(drained).hasSize(2);
    var wiley = drained.get(new LicenceMisses.Key("CROSSREF", "http://doi.wiley.com/10.1002/tdm_license_1.1"));
    assertThat(wiley.getKey()).isEqualTo(2L);
    assertThat(wiley.getValue()).isEqualTo("10.1/a");
    assertThat(drained.get(new LicenceMisses.Key("OAI", LicenceMisses.COPYRIGHT)).getKey()).isEqualTo(2L);
    assertThat(LicenceMisses.drain()).isEmpty();
  }

  @Test
  void aBoundedNumberOfValuesWaits() {
    for (int i = 0; i < LicenceMisses.MAX_PENDING + 10; i++) LicenceMisses.note("OAI", "licence " + i, null);
    LicenceMisses.note("OAI", "licence 1", null); // a known value is still counted
    assertThat(LicenceMisses.dropped()).isEqualTo(10);
    Map<LicenceMisses.Key, Map.Entry<Long, String>> drained = LicenceMisses.drain();
    assertThat(drained).hasSize(LicenceMisses.MAX_PENDING);
    assertThat(drained.get(new LicenceMisses.Key("OAI", "licence 1")).getKey()).isEqualTo(2L);
  }
}
