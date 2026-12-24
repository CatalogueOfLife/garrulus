package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.ActPatterns;
import org.catalogueoflife.garrulus.finder.api.ActPatterns.ActMatch;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The act markers of the blocks of one document, read once per text. {@link ActPatterns#find} is the dearest pattern of
 * the pipeline and most stages ask for the markers of the same blocks: asked anew each time, it was nearly half of the
 * finder's CPU. One instance per document, never shared between documents: it keeps their texts alive.
 */
public final class BlockActs {
  private final Map<String, List<ActMatch>> byText = new ConcurrentHashMap<>();
  private final Map<String, NameShape.Markers> markers = new ConcurrentHashMap<>();

  /** {@link ActPatterns#find} of the block text, unmodifiable. */
  List<ActMatch> of(String blockText) {
    return byText.computeIfAbsent(blockText, t -> List.copyOf(ActPatterns.find(t)));
  }

  /** The markers of the block text as bit sets, see {@link NameShape#actMarkers}. */
  NameShape.Markers markers(String blockText) {
    return markers.computeIfAbsent(blockText, t -> NameShape.actMarkers(of(t)));
  }
}
