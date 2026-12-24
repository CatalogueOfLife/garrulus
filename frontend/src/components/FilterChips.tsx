import type { ReactNode } from 'react';
import { CloseButton } from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { getCollection, getName, getSource, type WorkFilter } from '../api';
import { countryName } from '../countries';
import { actLabel } from '../hitNames';
import { SciName } from '../ui/SciName';
import classes from '../ui/list.module.css';
import { SuggestionName } from './TaxonPicker';

/**
 * The filters a link can set and the sidebar does not show, plus the taxon (its page is linked here): each named, with a
 * button that removes it. Without them such a list was shorter than its count promised and nothing said why. A title
 * that is not known yet, or cannot be loaded, is the id.
 */
export function FilterChips({ filter, taxonLabel, taxonRank, onChange }: {
  filter: WorkFilter; taxonLabel?: string; taxonRank?: string; onChange: (patch: WorkFilter, extra?: { taxonLabel?: string | null }) => void;
}) {
  const once = { staleTime: 600_000, retry: false } as const;
  const name = useQuery({ queryKey: ['name', filter.name], queryFn: () => getName(filter.name!), enabled: !!filter.name, ...once });
  const source = useQuery({ queryKey: ['source', filter.source], queryFn: () => getSource(filter.source!), enabled: !!filter.source, ...once });
  const collection = useQuery({
    queryKey: ['collection', filter.collection], queryFn: () => getCollection(filter.collection!), enabled: !!filter.collection, ...once,
  });
  const chips: { key: keyof WorkFilter; what: string; text: ReactNode }[] = [];
  if (filter.taxon) chips.push({ key: 'taxon', what: 'taxon', text: <>Taxon: <Link to={`/taxon/${encodeURIComponent(filter.taxon)}`}>{taxonLabel ? <SuggestionName text={taxonLabel} rank={taxonRank} /> : filter.taxon}</Link></> });
  if (filter.name) {
    const n = name.data;
    chips.push({ key: 'name', what: 'name', text: <>Name: <SciName name={n?.name ?? filter.name} rank={n?.rank} kind={n?.kind} to={`/name/${encodeURIComponent(filter.name)}`} /></> });
  }
  if (filter.mainSubjectOnly === 'true') chips.push({ key: 'mainSubjectOnly', what: 'main subject', text: 'As main subject only' });
  if (filter.source) chips.push({ key: 'source', what: 'journal', text: <>Journal: <Link to={`/source/${encodeURIComponent(filter.source)}`}>{source.data?.title ?? filter.source}</Link></> });
  if (filter.collection) chips.push({ key: 'collection', what: 'collection', text: `Collection: ${collection.data?.title ?? filter.collection}` });
  if (filter.country) chips.push({ key: 'country', what: 'country', text: `Journals from: ${countryName(filter.country)}` });
  if (filter.hasSpecies) chips.push({ key: 'hasSpecies', what: 'species', text: filter.hasSpecies === 'true' ? 'Naming species' : 'Not naming species' });
  if (filter.actType) chips.push({ key: 'actType', what: 'act', text: `With act: ${actLabel(filter.actType)}` });
  if (chips.length === 0) return null;
  return (
    <ul className={classes.chips} aria-label="Set filters">
      {chips.map((c) => (
        <li key={c.key} className={classes.count14}>
          <span>{c.text}</span>
          <CloseButton size="sm" aria-label={`Remove ${c.what} filter`}
            onClick={() => onChange({ [c.key]: undefined, offset: undefined }, c.key === 'taxon' ? { taxonLabel: null } : undefined)} />
        </li>
      ))}
    </ul>
  );
}
