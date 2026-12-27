import { Alert, Anchor, Input, Loader, NativeSelect, Pagination, SegmentedControl, Text, TextInput } from '@mantine/core';
import { useDebouncedValue } from '@mantine/hooks';
import { useQuery } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { listCollections, listSources } from '../api';
import { useMe } from '../auth/useMe';
import { JournalRow } from '../components/JournalRow';
import { RegisterJournalDialog } from '../components/RegisterJournalDialog';
import { EmptyState } from '../ui/EmptyState';
import { loadFailed } from '../ui/NotFound';
import styles from '../ui/pages.module.css';
import { usePageTitle } from '../usePageTitle';
import { levelLabel } from '../ui/tierLabel';

const LIMIT = 50;


export function JournalsPage() {
  usePageTitle('Journals');
  const [params, setParams] = useSearchParams();
  const q = params.get('q') ?? '';
  const level = params.get('level') ?? '';
  const collection = params.get('collection') ?? '';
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
  // the field follows the address (the menu's Journals link), but not the text it sent itself: more may be typed by then
  const sent = useRef(q);
  useEffect(() => {
    if (q === sent.current) return;
    sent.current = q;
    setText(q);
  }, [q]);
  useEffect(() => {
    if (debounced === q) return;
    sent.current = debounced;
    update({ q: debounced });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debounced]);

  const list = useQuery({
    queryKey: ['journals', q, level, collection, page],
    queryFn: ({ signal }) => listSources({ q, level, collection, limit: LIMIT, offset: (page - 1) * LIMIT }, signal),
    placeholderData: (prev) => prev,
  });
  const collections = useQuery({ queryKey: ['collections'], queryFn: () => listCollections(), staleTime: 600_000 });
  const curated = (collections.data ?? []).filter((c) => c.kind === 'CURATED');
  const websites = (collections.data ?? []).filter((c) => c.kind === 'DOMAIN');
  const pages = list.data ? Math.ceil(list.data.total / LIMIT) : 0;

  return (
    <div>
      <div className={styles.titleRow}>
        <h1 className={styles.pageTitle}>Journals</h1>
        {me.isPending ? null : <RegisterJournalDialog signedIn={!!me.data} />}
      </div>
      <div className={styles.filters}>
        <TextInput label="Title" placeholder="Search journals" value={text} onChange={(e) => setText(e.currentTarget.value)} />
        <Input.Wrapper label="Level" labelElement="div">
          <div><SegmentedControl aria-label="Level" value={level || 'ALL'} onChange={(v) => update({ level: v === 'ALL' ? '' : v })}
            data={[{ value: 'ALL', label: 'All' }, ...['TAXONOMIC', 'SPECIES', 'BROAD'].map((v) => ({ value: v, label: levelLabel(v) }))]} /></div>
        </Input.Wrapper>
        {/* nothing to choose from: no select */}
        {collections.data?.length ? (
          <NativeSelect label="Collection" value={collection} onChange={(e) => update({ collection: e.currentTarget.value })}>
            <option value="">Any</option>
            {curated.length ? <optgroup label="Collections">{curated.map((c) => <option key={c.slug} value={c.slug}>{c.title}</option>)}</optgroup> : null}
            {websites.length ? <optgroup label="Websites">{websites.map((c) => <option key={c.slug} value={c.slug}>{c.title}</option>)}</optgroup> : null}
          </NativeSelect>
        ) : null}
      </div>
      {curated.length ? (
        <Text size="sm" c="dimmed" mb="xs">
          Collections:{' '}
          {curated.map((c, i) => (
            <span key={c.slug}>{i > 0 ? ' · ' : null}<Anchor component={Link} to={`/collection/${encodeURIComponent(c.slug)}`} inherit>{c.title}</Anchor></span>
          ))}
        </Text>
      ) : null}
      {loadFailed(list) ? <Alert color="red">{(list.error as Error).message}</Alert>
        : !list.data ? <Loader size="sm" /> : (
          <>
            <p className={styles.count}>{list.data.total} {list.data.total === 1 ? 'journal' : 'journals'}</p>
            {list.data.results.length ? (
              <ul className={styles.ruled}>
                {list.data.results.map((s) => <JournalRow key={s.id} s={s} />)}
              </ul>
            ) : <EmptyState title="No journals match.">Change or clear the filters.</EmptyState>}
            {pages > 1 ? <Pagination mt="lg" total={pages} value={page} onChange={(p) => update({ page: p > 1 ? String(p) : '' }, true)} /> : null}
          </>
        )}
    </div>
  );
}
