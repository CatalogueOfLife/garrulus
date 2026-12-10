package org.catalogueoflife.garrulus.store.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.source.SourceDistinctMapper.DistinctPair;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class SourceDistinctMapperIT extends AbstractPostgresIT {

  @Autowired SourceDistinctMapper distinct;
  @Autowired JdbcTemplate jdbc;

  private long journal(String title) {
    return jdbc.queryForObject("INSERT INTO source (title, origin) VALUES (?, 'MANUAL') RETURNING id", Long.class, title);
  }

  @Test
  void markMarksEveryPair() {
    long a = journal("Distinct A");
    long b = journal("Distinct B");
    long c = journal("Distinct C");
    long[] s = java.util.stream.LongStream.of(a, b, c).sorted().toArray();
    assertThat(distinct.mark(List.of(s[2], s[0], s[1]))).isEqualTo(3);
    assertThat(distinct.among(List.of(s[0], s[1], s[2]))).containsExactlyInAnyOrder(new DistinctPair(s[0], s[1]),
        new DistinctPair(s[0], s[2]), new DistinctPair(s[1], s[2]));
    // marking again changes nothing, and a subset only sees its own pairs
    assertThat(distinct.mark(List.of(s[0], s[1]))).isZero();
    assertThat(distinct.among(List.of(s[0], s[1]))).containsExactly(new DistinctPair(s[0], s[1]));
  }

  @Test
  void unmarkRemovesPairs() {
    long a = journal("Unmark A");
    long b = journal("Unmark B");
    long c = journal("Unmark C");
    distinct.mark(List.of(a, b, c));
    assertThat(distinct.unmark(List.of(c, a))).isEqualTo(1);
    assertThat(distinct.among(List.of(a, b, c))).hasSize(2).doesNotContain(new DistinctPair(Math.min(a, c), Math.max(a, c)));
  }

  @Test
  void moveAllRepointsAndDropsSelfPairs() {
    long x = journal("Move X");
    long y = journal("Move Y");
    long z = journal("Move Z");
    long[] s = java.util.stream.LongStream.of(x, y, z).sorted().toArray();
    // (s0,s1) and (s1,s2); move s1 into s0: (s0,s0) dropped, (s0,s2) remains
    distinct.mark(List.of(s[0], s[1]));
    distinct.mark(List.of(s[1], s[2]));
    assertThat(distinct.moveAll(s[1], s[0])).isGreaterThanOrEqualTo(1);
    assertThat(distinct.among(List.of(s[0], s[1], s[2]))).containsExactly(new DistinctPair(s[0], s[2]));
  }

  @Test
  void moveAllNormalisesOrderAndDropsDuplicates() {
    long x = journal("Norm X");
    long y = journal("Norm Y");
    long z = journal("Norm Z");
    long[] s = java.util.stream.LongStream.of(x, y, z).sorted().toArray();
    // (s0,s2) and (s1,s2); move s0 into s1 -> (s1,s2) twice: one stays
    distinct.mark(List.of(s[0], s[2]));
    distinct.mark(List.of(s[1], s[2]));
    distinct.moveAll(s[0], s[1]);
    assertThat(distinct.among(List.of(s[0], s[1], s[2]))).containsExactly(new DistinctPair(s[1], s[2]));
  }

  @Test
  void moveAllOfAHigherIdIntoALowerOneFlipsTheStoredOrder() {
    long[] s = java.util.stream.LongStream.of(journal("Flip X"), journal("Flip Y"), journal("Flip Z")).sorted().toArray();
    // (s1,s2): s2 moves into s0, which is lower than s1: the row would read (s1,s0) and is stored as (s0,s1)
    distinct.mark(List.of(s[1], s[2]));
    assertThat(distinct.moveAll(s[2], s[0])).isEqualTo(1);
    assertThat(distinct.among(List.of(s[0], s[1], s[2]))).containsExactly(new DistinctPair(s[0], s[1]));
  }

  @Test
  void pairsGoWithTheirJournals() {
    long a = journal("Cascade A");
    long b = journal("Cascade B");
    distinct.mark(List.of(a, b));
    jdbc.update("DELETE FROM source WHERE id = ?", b);
    assertThat(distinct.among(List.of(a, b))).isEmpty();
  }
}
