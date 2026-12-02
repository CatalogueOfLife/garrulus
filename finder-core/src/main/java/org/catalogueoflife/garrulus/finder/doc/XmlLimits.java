package org.catalogueoflife.garrulus.finder.doc;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.stream.XMLInputFactory;
import java.util.List;

/**
 * Lifts the JDK's entity size limits on a parser that never reads a DTD.
 *
 * <p>JDK 25's {@code jaxp.properties} stops a document once entity references have added 100,000 characters
 * ({@code jdk.xml.maxGeneralEntitySizeLimit}, {@code totalEntitySizeLimit}, {@code entityReplacementLimit}). The five
 * predefined entities count too, so a 6 MB OAI-PMH page of JATS with 173,000 escaped {@code &lt;} and {@code &gt;}
 * failed. Without a DTD no other entity can be declared, nothing can expand, and these limits guard nothing; the
 * expansion limit ({@code jdk.xml.entityExpansionLimit}) stays. Only for factories that refuse or ignore DTDs.
 */
public final class XmlLimits {
  private static final List<String> SIZE_LIMITS = List.of("jdk.xml.maxGeneralEntitySizeLimit",
      "jdk.xml.totalEntitySizeLimit", "jdk.xml.entityReplacementLimit");

  private XmlLimits() {}

  /** Lifts the size limits on a StAX factory; an implementation without them (not the JDK's) is left as it is. */
  public static XMLInputFactory lift(XMLInputFactory f) {
    for (String p : SIZE_LIMITS) {
      try {
        f.setProperty(p, "0");
      } catch (IllegalArgumentException ignored) {
        // not the JDK's implementation: it has no such limit
      }
    }
    return f;
  }

  /** Lifts the size limits on a DOM factory; an implementation without them (not the JDK's) is left as it is. */
  public static DocumentBuilderFactory lift(DocumentBuilderFactory f) {
    for (String p : SIZE_LIMITS) {
      try {
        f.setAttribute(p, "0");
      } catch (IllegalArgumentException ignored) {
        // not the JDK's implementation: it has no such limit
      }
    }
    return f;
  }
}
