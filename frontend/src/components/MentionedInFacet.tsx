import { useRef } from 'react';
import { Text } from '@mantine/core';
import type { FacetCount } from '../api';
import { FacetGroup } from '../ui/FacetGroup';
import list from '../ui/list.module.css';
import { FULL_TEXT_HINT, PARTS } from './MentionedInFilter';

/**
 * "Mentioned in" as a facet with counts: the API's `mentionedIn` facet (per part the total with that part alone, the
 * selected part ignored), so ask for it with the list query. A click selects one part, a second click clears it; a URL
 * with several parts shows none as current. While a new answer loads the last counts stay. `bare` leaves out the
 * side-column spacing, for the search sidebar's facet list.
 */
export function MentionedInFacet({ counts, value, onChange, bare = false }: {
  /** The `mentionedIn` facet of the page's works query; undefined while it loads. */
  counts?: FacetCount[];
  value: string[];
  onChange: (v: string[]) => void;
  bare?: boolean;
}) {
  const last = useRef(counts);
  if (counts) last.current = counts;
  const byPart = new Map((counts ?? last.current ?? []).map((c) => [c.value, c.count]));
  return (
    <div className={bare ? undefined : list.sideFacet}>
      <FacetGroup title="Mentioned in" current={value.length === 1 ? value[0] : undefined}
        onSelect={(v) => onChange(v ? [v] : [])}
        items={PARTS.map((p) => ({ value: p.value, label: p.label, count: byPart.get(p.value) }))} />
      <Text size="xs" c="dimmed" mt={4}>{FULL_TEXT_HINT}</Text>
    </div>
  );
}
