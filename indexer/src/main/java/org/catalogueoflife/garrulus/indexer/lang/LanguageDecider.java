package org.catalogueoflife.garrulus.indexer.lang;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.catalogueoflife.garrulus.store.lang.LanguageCodes;
import org.catalogueoflife.garrulus.store.lang.LanguageEvidence;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Decides the language of a work from its evidence. The first that applies:
 * <ol>
 *   <li>FULLTEXT (its stored confidence is the winning language's share of the body's letters,
 *   {@link LanguageDetector#detectBody}; at least {@code min-confidence}): the body decides whenever it is read;</li>
 *   <li>DECLARED (by layer MAGTECH, JSTAGE, SCIELO, OAI, EUROPEPMC, other layers after them);</li>
 *   <li>an OPENALEX/LEGACY language the detector does not know (Uzbek), unless the journal's languages are known and
 *   lack it: kept against any detection but a clear English one (M6c finding L1; reported as {@code OPENALEX}, or
 *   {@code DETECTED} for the English);</li>
 *   <li>DETECTED (its stored confidence is the detector's margin over the second best language, at least
 *   {@code min-margin}): a title with at least {@code title-margin} decides alone; else the detection agreeing with
 *   OpenAlex, then one from the abstract or body, then the larger margin (finding L2);</li>
 *   <li>OPENALEX or else LEGACY (both reported as {@code OPENALEX}: the legacy values came from the first layer, almost
 *   always OpenAlex), a detector language or one the journal has;</li>
 *   <li>JOURNAL (the journal has exactly one language), else UNDECIDED with no language.</li>
 * </ol>
 */
@Component
public class LanguageDecider {

  public record Decision(@Nullable String lang, String source) {}

  private static final List<String> DECLARED_ORDER =
      List.of("MAGTECH", "JSTAGE", "SCIELO", "OAI", "EUROPEPMC");

  private final LanguageProperties props;

  public LanguageDecider(LanguageProperties props) {
    this.props = props;
  }

  public Decision decide(List<LanguageEvidence> ev, List<String> journalLanguages) {
    Optional<LanguageEvidence> fulltext = confident(ev, "FULLTEXT");
    if (fulltext.isPresent()) return decision(fulltext.get(), "FULLTEXT");

    Optional<LanguageEvidence> declared = ev.stream()
        .filter(e -> "DECLARED".equals(e.kind()) && LanguageCodes.normalise(e.lang()) != null)
        .min(Comparator.comparingInt(e -> rank(e.source())));
    if (declared.isPresent()) return decision(declared.get(), "DECLARED");

    List<String> journal = journalLanguages.stream().map(LanguageCodes::normalise).filter(l -> l != null)
        .distinct().toList();
    List<LanguageEvidence> detections = ev.stream().filter(e -> "DETECTED".equals(e.kind()) && clear(e)).toList();

    // L1: the detector cannot tell this language, so its detections do not refute OpenAlex, except a clear English
    Optional<LanguageEvidence> unknown = openalex(ev)
        .filter(e -> !LanguageDetector.supports(LanguageCodes.normalise(e.lang())))
        .filter(e -> journal.isEmpty() || journal.contains(LanguageCodes.normalise(e.lang())));
    if (unknown.isPresent()) {
      Optional<LanguageEvidence> english = detections.stream()
          .filter(e -> "en".equals(LanguageCodes.normalise(e.lang())))
          .max(Comparator.comparing(LanguageEvidence::confidence));
      return english.isPresent() ? decision(english.get(), "DETECTED") : decision(unknown.get(), "OPENALEX");
    }

    Optional<LanguageEvidence> strongTitle = detections.stream()
        .filter(e -> title(e) && e.confidence() >= props.titleMargin())
        .max(Comparator.comparing(LanguageEvidence::confidence));
    if (strongTitle.isPresent()) return decision(strongTitle.get(), "DETECTED");
    // L2: a weak title does not outvote the rest
    String oa = openalex(ev).map(e -> LanguageCodes.normalise(e.lang())).orElse(null);
    Optional<LanguageEvidence> detected = detections.stream()
        .min(Comparator.<LanguageEvidence>comparingInt(e -> LanguageCodes.normalise(e.lang()).equals(oa) ? 0 : 1)
            .thenComparingInt(e -> title(e) ? 1 : 0)
            .thenComparing(Comparator.comparing(LanguageEvidence::confidence).reversed()));
    if (detected.isPresent()) return decision(detected.get(), "DETECTED");
    for (String kind : List.of("OPENALEX", "LEGACY")) {
      Optional<LanguageEvidence> e = ev.stream()
          .filter(x -> kind.equals(x.kind()) && LanguageCodes.normalise(x.lang()) != null)
          // a language the detector cannot tell (Uzbek on a Latin-name title) is trusted only if the journal has it
          .filter(x -> LanguageDetector.supports(LanguageCodes.normalise(x.lang()))
              || journal.contains(LanguageCodes.normalise(x.lang())))
          .findFirst();
      if (e.isPresent()) return decision(e.get(), "OPENALEX");
    }

    if (journal.size() == 1) return new Decision(journal.get(0), "JOURNAL");
    return new Decision(null, "UNDECIDED");
  }

  /** The first OpenAlex evidence with a language, else the first legacy one. */
  private static Optional<LanguageEvidence> openalex(List<LanguageEvidence> ev) {
    for (String kind : List.of("OPENALEX", "LEGACY")) {
      Optional<LanguageEvidence> e = ev.stream()
          .filter(x -> kind.equals(x.kind()) && LanguageCodes.normalise(x.lang()) != null).findFirst();
      if (e.isPresent()) return e;
    }
    return Optional.empty();
  }

  private static boolean title(LanguageEvidence e) {
    return e.source().contains("TITLE");
  }

  private Optional<LanguageEvidence> confident(List<LanguageEvidence> ev, String kind) {
    return ev.stream().filter(e -> kind.equals(e.kind()) && usable(e))
        .max(Comparator.comparing(LanguageEvidence::confidence));
  }

  private boolean usable(LanguageEvidence e) {
    return LanguageCodes.normalise(e.lang()) != null && e.confidence() != null
        && e.confidence() >= props.minConfidence();
  }

  /** DETECTED evidence stores the margin of the best over the second best language, not Lingua's top value. */
  private boolean clear(LanguageEvidence e) {
    return LanguageCodes.normalise(e.lang()) != null && e.confidence() != null && e.confidence() >= props.minMargin();
  }

  private static Decision decision(LanguageEvidence e, String source) {
    return new Decision(LanguageCodes.normalise(e.lang()), source);
  }

  private static int rank(String source) {
    int i = DECLARED_ORDER.indexOf(source);
    return i < 0 ? DECLARED_ORDER.size() : i;
  }
}
