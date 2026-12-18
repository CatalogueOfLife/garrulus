package org.catalogueoflife.garrulus.indexer.layer.html;

import java.time.Period;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * What an adapter promises about every issue it reads; {@link ExpectationCheck} holds a read issue to it. A fill of 0
 * means the site has no such field and it is not checked. {@code cadence} is how often the site gets a new issue; null
 * when the site has no cadence worth a notice (no {@code HTML_ADAPTER_QUIET}).
 */
public record Expectations(int minEntries, double authorsFill, double linkFill, double parseRate,
    @Nullable Pattern keyPattern, @Nullable Period cadence) {}
