package org.catalogueoflife.garrulus.indexer.link.work;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.link.DoiBatching;
import org.catalogueoflife.garrulus.indexer.link.IdentifierLookup;
import org.catalogueoflife.garrulus.indexer.link.LinkProperties;
import org.catalogueoflife.garrulus.indexer.link.LinkTarget;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.springframework.stereotype.Component;

/** A work whose DOI Crossref knows has the CROSSREF identifier (the DOI), the record behind the link. */
@Component
public class CrossrefLinkLookup implements IdentifierLookup {

  public static final String NAME = "crossref";

  private final CrossrefClient crossref;
  private final LinkProperties props;

  public CrossrefLinkLookup(CrossrefClient crossref, LinkProperties props) {
    this.crossref = crossref;
    this.props = props;
  }

  @Override public String name() { return NAME; }
  @Override public List<String> schemes() { return List.of(IdScheme.CROSSREF.code()); }
  @Override public IdScheme.Entity appliesTo() { return IdScheme.Entity.WORK; }
  @Override public boolean enabled() { return props.enabled(NAME); }
  @Override public int order() { return 20; }
  /** Crossref answers 100 DOIs about as fast as a few, and it is the number of requests that it limits. */
  @Override public int batchSize() { return 100; }

  @Override
  public boolean applies(LinkTarget t) {
    return t.doi() != null && !t.has(IdScheme.CROSSREF.code());
  }

  @Override
  public Map<Long, List<Identifier>> lookup(List<LinkTarget> batch) {
    Set<String> known = new HashSet<>();
    for (List<String> dois : DoiBatching.split(batch.stream().map(LinkTarget::doi).distinct().toList(),
        CrossrefClient.MAX_DOI_CHARS)) {
      DoiBatching.each(dois, crossref::existingDois).forEach(known::addAll);
    }
    Map<Long, List<Identifier>> out = new HashMap<>();
    for (LinkTarget t : batch) {
      if (known.contains(DoiBatching.key(t.doi()))) out.put(t.id(), List.of(new Identifier(IdScheme.CROSSREF.code(), t.doi())));
    }
    return out;
  }
}
