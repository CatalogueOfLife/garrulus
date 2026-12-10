package org.catalogueoflife.garrulus.store.html;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** The HTML layer's state per route ({@code html_route}) and per issue ({@code html_issue}). */
@Mapper
public interface HtmlStateMapper {

  @Nullable HtmlRoute route(@Param("routeId") long routeId);

  /** Inserts or replaces the route's state. Returns 1. */
  int upsertRoute(@Param("r") HtmlRoute r);

  /** The route's issues in key order. */
  List<HtmlIssue> issues(@Param("routeId") long routeId);

  @Nullable HtmlIssue issue(@Param("routeId") long routeId, @Param("issueKey") String issueKey);

  /** Inserts or replaces the issue, keeping {@code first_seen} of an existing one. Returns 1. */
  int upsertIssue(@Param("i") HtmlIssue i);
}
