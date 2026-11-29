import { Text } from '@mantine/core';
import { useQueries } from '@tanstack/react-query';
import { searchWorks, type WorkFilter } from '../api';
import { FacetGroup } from '../ui/FacetGroup';
import list from '../ui/list.module.css';
import { FULL_TEXT_HINT, PARTS } from './MentionedInFilter';

/**
 * "Mentioned in" as a facet with counts, without a facet in the API: one count query (limit 1, its total) per part,
 * with the page's other filters and without its own. A click selects one part, a second click clears it; a URL with
 * several parts shows none as current.
 */
export function MentionedInFacet({ filter, queryKey, value, onChange }: {
  /** The page's works filter, without mentionedIn. */
  filter: WorkFilter;
  /** What identifies that filter in the query cache (the page and its other filter values). */
  queryKey: unknown[];
  value: string[];
  onChange: (v: string[]) => void;
}) {
  const counts = useQueries({
    queries: PARTS.map((p) => ({
      queryKey: ['mentioned-in-count', ...queryKey, p.value],
      queryFn: () => searchWorks({ ...filter, limit: '1', offset: undefined, mentionedIn: [p.value] }),
    })),
  });
  return (
    <div className={list.sideFacet}>
      <FacetGroup title="Mentioned in" current={value.length === 1 ? value[0] : undefined}
        onSelect={(v) => onChange(v ? [v] : [])}
        items={PARTS.map((p, i) => ({ value: p.value, label: p.label, count: counts[i].data?.total }))} />
      <Text size="xs" c="dimmed" mt={4}>{FULL_TEXT_HINT}</Text>
    </div>
  );
}
