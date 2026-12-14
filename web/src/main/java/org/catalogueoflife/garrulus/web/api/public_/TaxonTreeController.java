package org.catalogueoflife.garrulus.web.api.public_;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.catalogueoflife.garrulus.store.stats.TaxonCount;
import org.catalogueoflife.garrulus.store.stats.TaxonTreeMapper;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The COL taxa of the listed works as a tree to drill into, read from the tables {@code REBUILD_STATS} fills (as of the
 * last night; nothing is counted live): all works or a year range ({@code taxon_stats}), or one journal over all years
 * ({@code source_taxon_stats}). The tree opens at the lowest common root: from the top it goes down while a taxon has
 * a single child holding every one of its works. Several top taxa share a root "All" without id or count.
 */
@RestController
public class TaxonTreeController {

  /** Children answered unless {@code all}. */
  static final int CHILDREN = 20;
  private static final int MAX_DEPTH = 100;

  /** {@code rootId}: the lowest common root, which stands for no focus (null for "All" or no tree). */
  public record TaxonTree(@Nullable String rootId, List<TaxonCount> path, List<TaxonCount> children, int childrenTotal) {}

  private final TaxonTreeMapper tree;

  public TaxonTreeController(TaxonTreeMapper tree) {
    this.tree = tree;
  }

  /** {@code path} runs from the root to the focus ({@code taxon}, else the root); {@code children} are the focus's. */
  @GetMapping("/api/stats/taxa")
  public TaxonTree taxa(@RequestParam(required = false) @Nullable String taxon,
      @RequestParam(required = false) @Nullable Long source,
      @RequestParam(required = false) @Nullable Integer yearFrom, @RequestParam(required = false) @Nullable Integer yearTo,
      @RequestParam(required = false) @Nullable Boolean hasActs, @RequestParam(defaultValue = "false") boolean all) {
    if (source != null && (yearFrom != null || yearTo != null)) {
      throw WorkController.bad("a journal's tree covers all years: give source or years, not both");
    }
    if (Boolean.FALSE.equals(hasActs)) {
      throw WorkController.bad("the tree counts papers with acts (hasActs=true) or all papers, not those without acts");
    }
    boolean acts = Boolean.TRUE.equals(hasActs);
    String focus = taxon == null || taxon.isBlank() ? null : taxon.strip();
    List<TaxonCount> focusPath = focus == null ? List.of() : tree.path(focus, source, yearFrom, yearTo, acts);
    if (focus != null && focusPath.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown taxon " + focus);
    }
    // the lowest common root and its children
    List<TaxonCount> kids = tree.children(null, source, yearFrom, yearTo, acts);
    TaxonCount root;
    if (kids.isEmpty()) {
      return new TaxonTree(null, List.of(), List.of(), 0);
    } else if (kids.size() > 1) {
      root = new TaxonCount(null, "All", null, null);
    } else {
      root = kids.getFirst();
      kids = tree.children(root.id(), source, yearFrom, yearTo, acts);
      for (int depth = 0; depth < MAX_DEPTH && kids.size() == 1 && Objects.equals(kids.getFirst().works(), root.works()); depth++) {
        root = kids.getFirst();
        kids = tree.children(root.id(), source, yearFrom, yearTo, acts);
      }
    }
    List<TaxonCount> path = new ArrayList<>();
    if (focus == null) {
      path.add(root);
    } else {
      if (root.id() == null) {
        path.add(root);
        path.addAll(focusPath);
      } else {
        int at = -1;
        for (int i = 0; i < focusPath.size(); i++) {
          if (root.id().equals(focusPath.get(i).id())) {
            at = i;
          }
        }
        // a focus at or below the root runs from the root, any other from the top
        path.addAll(at < 0 ? focusPath : focusPath.subList(at, focusPath.size()));
      }
      if (!focus.equals(root.id())) {
        kids = tree.children(focus, source, yearFrom, yearTo, acts);
      }
    }
    int total = kids.size();
    return new TaxonTree(root.id(), path, all || total <= CHILDREN ? kids : kids.subList(0, CHILDREN), total);
  }
}
