package org.catalogueoflife.garrulus.indexer.content.topup;

import java.util.List;
import java.util.Optional;
import org.catalogueoflife.garrulus.indexer.content.route.EuropePmcProbe;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClient;
import org.catalogueoflife.garrulus.indexer.layer.magtech.MagtechAbstracts;
import org.catalogueoflife.garrulus.indexer.link.DoiBatching;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The abstract from Europe PMC: the {@code abstractText} (inline HTML, stored as JATS like the Europe PMC layer does)
 * of the work's DOI as {@link EuropePmcProbe} has it (asked in batches, {@code resultType=core}), else, for a work with
 * a PMID, of {@code EXT_ID:<pmid> AND SRC:MED}. Free and keyless, on by default; {@code garrulus.content.topup.europepmc.enabled=false} switches it off
 * (it shares www.ebi.ac.uk with the Europe PMC layer, route and lookups).
 */
@Component
@Order(10)
public class EuropePmcAbstract implements AbstractTopUp {

  public static final String SERVICE = "EUROPEPMC";

  private final EuropePmcSearchClient client;
  private final EuropePmcProbe probe;
  private final WorkIdentifierMapper identifiers;
  private final boolean enabled;

  /** With a probe of its own that asks Europe PMC for each DOI alone (tests). */
  public EuropePmcAbstract(PoliteHttp http, WorkIdentifierMapper identifiers, String baseUrl, boolean enabled) {
    this(http, new EuropePmcProbe(http, baseUrl), identifiers, baseUrl, enabled);
  }

  @Autowired
  public EuropePmcAbstract(PoliteHttp http, EuropePmcProbe probe, WorkIdentifierMapper identifiers,
      @Value("${garrulus.europepmc.base-url:https://www.ebi.ac.uk/europepmc/webservices}") String baseUrl,
      @Value("${garrulus.content.topup.europepmc.enabled:true}") boolean enabled) {
    this.client = new EuropePmcSearchClient(http, baseUrl);
    this.probe = probe;
    this.identifiers = identifiers;
    this.enabled = enabled;
  }

  @Override
  public String service() {
    return SERVICE;
  }

  @Override
  public boolean enabled() {
    return enabled;
  }

  @Override
  public boolean applies(Work w, @Nullable Source s) {
    return pmid(w) != null || quotableDoi(w) != null;
  }

  private @Nullable String pmid(Work w) {
    return w.id() == null ? null : identifiers.list(w.id()).stream()
        .filter(i -> IdScheme.PMID.code().equals(i.scheme())).map(i -> i.value()).findFirst().orElse(null);
  }

  private static @Nullable String quotableDoi(Work w) {
    return w.doi() != null && !w.doi().isBlank() && DoiBatching.quotable(w.doi()) ? w.doi() : null;
  }

  @Override
  public Optional<TopUpResult> fetch(Work w, @Nullable Source s) {
    if (quotableDoi(w) != null) {
      Optional<TopUpResult> byDoi = result(probe.probe(w).abstractHtml());
      if (byDoi.isPresent()) return byDoi;
    }
    String pmid = pmid(w);
    if (pmid == null) return Optional.empty();
    for (JsonNode r : client.search("EXT_ID:" + pmid + " AND SRC:MED", null).results()) {
      Optional<TopUpResult> got = result(r.path("abstractText").asString(""));
      if (got.isPresent()) return got;
    }
    return Optional.empty();
  }

  private static Optional<TopUpResult> result(@Nullable String html) {
    if (html == null || html.isBlank()) return Optional.empty();
    String jats = MagtechAbstracts.toJats(html.strip());
    if (jats.isEmpty()) return Optional.empty();
    return Optional.of(new TopUpResult(null, jats, null, "EUROPEPMC", List.of(), null));
  }
}
