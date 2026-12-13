import { Alert, Anchor, Loader, Pagination, SegmentedControl, Text, TextInput } from '@mantine/core';
import { useDebouncedValue } from '@mantine/hooks';
import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { listSources, type SourceItem } from '../api';
import { useMe } from '../auth/useMe';
import { CeasedBadge } from '../components/CeasedBadge';
import { RegisterJournalDialog } from '../components/RegisterJournalDialog';
import { EmptyState } from '../ui/EmptyState';
import styles from '../ui/pages.module.css';
import { usePageTitle } from '../usePageTitle';
import { sentence } from '../ui/sentence';
import { levelLabel } from '../ui/tierLabel';

const LIMIT = 50;


function Row({ s }: { s: SourceItem }) {
  const facts = [
    s.speciesPerWork != null ? `${s.speciesPerWork.toFixed(1)} species per paper` : null,
    s.actShare != null && s.actShare > 0 ? `${Math.round(s.actShare * 100)}% with nomenclatural acts` : null,
  ];
  return (
    <li>
      <div className={styles.rowLine}>
        <Anchor component={Link} to={`/source/${s.id}`} underline="hover" className={styles.rowTitle}>{s.title}</Anchor>
        {s.worksPerYear != null ? <span className={styles.rowCount}>{s.worksPerYear} papers a year</span> : null}
      </div>
      <p className={styles.rowMeta}>{[s.level ? levelLabel(s.level) : null, sentence(s.oaModel), s.publisher, ...facts].filter(Boolean).join(' · ')}</p>
      <CeasedBadge status={s.publicationStatus} lastIssueYear={s.lastIssueYear} continuedBy={s.continuedBy} />
    </li>
  );
}

export function JournalsPage() {
  usePageTitle('Journals');
  const [params, setParams] = useSearchParams();
  const q = params.get('q') ?? '';
  const level = params.get('level') ?? '';
  const page = Math.max(1, Number(params.get('page')) || 1);
  const me = useMe();
  const [text, setText] = useState(q);
  const [debounced] = useDebouncedValue(text.trim(), 300);

  const update = (changes: Record<string, string>, keepPage = false) => {
    const next = new URLSearchParams(params);
    for (const [k, v] of Object.entries(changes)) (v ? next.set(k, v) : next.delete(k));
    if (!keepPage) next.delete('page');
    setParams(next, { replace: true });
  };
  useEffect(() => {
    if (debounced !== q) update({ q: debounced });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debounced]);

  const list = useQuery({
    queryKey: ['journals', q, level, page],
    queryFn: () => listSources({ q, level, limit: LIMIT, offset: (page - 1) * LIMIT }),
    placeholderData: (prev) => prev,
  });
  const pages = list.data ? Math.ceil(list.data.total / LIMIT) : 0;

  return (
    <div>
      <div className={styles.titleRow}>
        <h1 className={styles.pageTitle}>Journals</h1>
        {me.isPending ? null : <RegisterJournalDialog signedIn={!!me.data} />}
      </div>
      <div className={styles.filters}>
        <TextInput label="Title" placeholder="Search journals" value={text} onChange={(e) => setText(e.currentTarget.value)} />
        <div>
          <Text size="sm" fw={500}>Level</Text>
          <SegmentedControl aria-label="Level" value={level || 'ALL'} onChange={(v) => update({ level: v === 'ALL' ? '' : v })}
            data={[{ value: 'ALL', label: 'All' }, ...['TAXONOMIC', 'SPECIES', 'BROAD'].map((v) => ({ value: v, label: levelLabel(v) }))]} />
        </div>
      </div>
      {list.isError ? <Alert color="red">{(list.error as Error).message}</Alert>
        : !list.data ? <Loader size="sm" /> : (
          <>
            <p className={styles.count}>{list.data.total} {list.data.total === 1 ? 'journal' : 'journals'}</p>
            {list.data.results.length ? (
              <ul className={styles.ruled}>
                {list.data.results.map((s) => <Row key={s.id} s={s} />)}
              </ul>
            ) : <EmptyState title="No journals match.">Change or clear the filters.</EmptyState>}
            {pages > 1 ? <Pagination mt="lg" total={pages} value={page} onChange={(p) => update({ page: p > 1 ? String(p) : '' }, true)} /> : null}
          </>
        )}
    </div>
  );
}
