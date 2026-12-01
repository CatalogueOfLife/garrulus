package org.catalogueoflife.garrulus.eval.corpus;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The abstract-only variant of a gold document: its TITLE and ABSTRACT blocks with the names, acts and contexts in them,
 * offsets unchanged. The live index is mostly abstracts, so the judge trains on such variants of the full-text Pensoft
 * articles as well.
 */
public final class AbstractOnly {
  private AbstractOnly() {}

  static final Set<BlockType> KEPT = Set.of(BlockType.TITLE, BlockType.ABSTRACT);

  /** The variant; its docId gets the suffix {@code #abs}. */
  public static GoldDocument of(GoldDocument g) {
    List<Block> blocks = g.document().blocks().stream().filter(b -> KEPT.contains(b.type())).toList();
    Set<String> ids = blocks.stream().map(Block::id).collect(Collectors.toSet());
    Document d = new Document(g.document().id() + "#abs", g.document().language(), blocks, g.document().meta());
    return new GoldDocument(g.docId() + "#abs", g.corpus(), g.split(), g.license(), g.textRetained(), g.textSha256(), d,
        g.names().stream().filter(n -> ids.contains(n.blockId())).toList(),
        g.acts().stream().filter(a -> ids.contains(a.blockId())).toList(),
        g.contexts().stream().filter(c -> ids.contains(c.blockId())).toList(),
        g.mainSubjectNames());
  }
}
