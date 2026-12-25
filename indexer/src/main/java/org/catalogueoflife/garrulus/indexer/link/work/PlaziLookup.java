package org.catalogueoflife.garrulus.indexer.link.work;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.link.DoiBatching;
import org.catalogueoflife.garrulus.indexer.link.IdentifierLookup;
import org.catalogueoflife.garrulus.indexer.link.LinkHttp;
import org.catalogueoflife.garrulus.indexer.link.LinkProperties;
import org.catalogueoflife.garrulus.indexer.link.LinkTarget;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * The Plazi article of a work by its DOI: {@code srsStats/stats} of TreatmentBank filtered on {@code pubLnk.articleDoi},
 * the {@code DocArticleUuid} of the row of exactly that DOI. Asked in batches; a DOI with other than plain characters
 * alone. Same gate as {@link ZenodoBlrLookup}.
 */
@Component
public class PlaziLookup implements IdentifierLookup {

  public static final String NAME = "plazi";

  private final PoliteHttp http;
  private final LinkProperties props;
  private final String base;

  public PlaziLookup(PoliteHttp http, LinkProperties props,
      @Value("${garrulus.links.plazi.base-url:https://tb.plazi.org/GgServer/srsStats/stats}") String baseUrl) {
    this.http = http;
    this.props = props;
    this.base = LinkHttp.trimSlash(baseUrl);
  }

  @Override public String name() { return NAME; }
  @Override public List<String> schemes() { return List.of(IdScheme.PLAZI.code()); }
  @Override public IdScheme.Entity appliesTo() { return IdScheme.Entity.WORK; }
  @Override public boolean enabled() { return props.enabled(NAME); }
  @Override public int order() { return 60; }
  /** 50 DOIs are answered as fast as one (about a second, 2026-12-25). */
  @Override public int batchSize() { return 50; }

  @Override
  public boolean applies(LinkTarget t) {
    return t.doi() != null && !t.has(IdScheme.PLAZI.code()) && (t.hasActs() || t.plaziOrBlrJournal())
        && DoiBatching.quotable(t.doi());
  }

  @Override
  public Map<Long, List<Identifier>> lookup(List<LinkTarget> batch) {
    Map<String, String> uuids = new HashMap<>();
    DoiBatching.each(batch.stream().map(LinkTarget::doi).distinct().toList(), this::articles)
        .forEach(m -> m.forEach(uuids::putIfAbsent));
    Map<Long, List<Identifier>> out = new HashMap<>();
    for (LinkTarget t : batch) {
      String uuid = uuids.get(DoiBatching.key(t.doi()));
      if (uuid != null) out.put(t.id(), List.of(new Identifier(IdScheme.PLAZI.code(), uuid)));
    }
    return out;
  }

  /** The article ids of the DOIs Plazi has, by DOI key; a filter of quoted values separated by spaces matches any of them. */
  private Map<String, String> articles(List<String> dois) {
    String filter = dois.stream().map(d -> "\"" + d + "\"").collect(Collectors.joining(" "));
    URI uri = URI.create(base + "?outputFields=" + LinkHttp.enc("doc.articleUuid pubLnk.articleDoi")
        + "&groupingFields=" + LinkHttp.enc("doc.articleUuid pubLnk.articleDoi") + "&FP-pubLnk.articleDoi="
        + LinkHttp.enc(filter) + "&format=JSON");
    Map<String, String> out = new HashMap<>();
    for (JsonNode row : LinkHttp.json(http, uri, "application/json", "Plazi").path("data")) {
      String uuid = row.path("DocArticleUuid").asString("");
      if (!uuid.isBlank()) out.putIfAbsent(DoiBatching.key(row.path("PubLnkArticleDoi").asString("")), uuid);
    }
    return out;
  }
}
