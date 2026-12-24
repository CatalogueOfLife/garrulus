package org.catalogueoflife.garrulus.finder.pipeline;

import org.gbif.nameparser.api.NomCode;
import org.jspecify.annotations.Nullable;

/** @param acts the act markers of the document's blocks, shared by the generators and the later stages */
public record GenerationContext(@Nullable NomCode codeHint, BlockActs acts) {
  public GenerationContext(@Nullable NomCode codeHint) {
    this(codeHint, new BlockActs());
  }
}
