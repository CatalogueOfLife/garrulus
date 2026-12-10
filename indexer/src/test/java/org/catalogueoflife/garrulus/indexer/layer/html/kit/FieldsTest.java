package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class FieldsTest {

  @Test
  void authorsSplit() {
    assertThat(Fields.authors("M. BALKENOHL")).containsExactly("M. BALKENOHL");
    assertThat(Fields.authors("BULIRSCH P. & MAGRINI P.")).containsExactly("BULIRSCH P.", "MAGRINI P.");
    assertThat(Fields.authors("Evenhuis, N.L. & Pape, T.")).containsExactly("Evenhuis, N.L.", "Pape, T.");
    assertThat(Fields.authors("Jérôme Constant, Ana Pérez y Luis Gil"))
        .containsExactly("Jérôme Constant", "Ana Pérez", "Luis Gil");
  }

  @Test
  void authorsOtherSeparators() {
    assertThat(Fields.authors("A. Müller; B. Schmidt und C. Weber")).containsExactly("A. Müller", "B. Schmidt", "C. Weber");
    assertThat(Fields.authors("Jean Dupont et Marie Curie")).containsExactly("Jean Dupont", "Marie Curie");
    assertThat(Fields.authors("")).isEqualTo(List.of());
    assertThat(Fields.authors(null)).isEqualTo(List.of());
  }

  @Test
  void authorsSurnameCommaInitialsList() {
    assertThat(Fields.authors("Evenhuis, N.L., Pape, T., Smith, J.A."))
        .containsExactly("Evenhuis, N.L.", "Pape, T.", "Smith, J.A.");
  }

  @Test
  void pagesNormalised() {
    assertThat(Fields.pages("pp. 1−19")).isEqualTo("1-19");
    assertThat(Fields.pages("pp. 1–19")).isEqualTo("1-19");
    assertThat(Fields.pages("p. 7")).isEqualTo("7");
    assertThat(Fields.pages("pages 12 - 30")).isEqualTo("12-30");
    assertThat(Fields.pages("no pages here")).isNull();
    assertThat(Fields.pages(null)).isNull();
  }
}
