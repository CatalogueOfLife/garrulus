import { useState, type ReactNode } from 'react';
import { Alert, Button, Group, Modal, SimpleGrid, Text } from '@mantine/core';
import { useMutation, useQueries, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { ApiError, findAdminDuplicates, mergeAdminSource, type AdminSource, type DuplicateSource } from '../../api';
import classes from './admin.module.css';
import { errMessage } from './adminUi';

/** What the confirmation shows of a journal; `works` may be unknown (the admin list does not count them). */
export interface MergeSide {
  id: number; title: string; tier: string; publicationStatus: string; issns: string[];
  openalexId?: string | null; works?: number;
}
export const sideOfSource = (s: AdminSource): MergeSide => ({
  id: s.id, title: s.title, tier: s.tier, publicationStatus: s.publicationStatus, issns: s.issns, openalexId: s.openalexId,
});
export const sideOfDuplicate = (s: DuplicateSource): MergeSide => ({
  id: s.id, title: s.title, tier: s.tier, publicationStatus: s.publicationStatus, issns: s.issns, openalexId: s.openalexId, works: s.works,
});

const journalLink = (id: number) => <Link to={`/admin/journals/${id}`}>{`journal ${id}`}</Link>;

/** The server's refusals of a merge, in words; a 409 that names a journal links it. */
export function mergeProblem(e: unknown, from: MergeSide, into: MergeSide): ReactNode {
  if (e instanceof ApiError) {
    const b = (e.body ?? {}) as { error?: string; into?: number; mergedInto?: number };
    if (e.status === 409 && b.error === 'different OpenAlex ids') {
      return 'The two journals have different OpenAlex ids, so they are not the same journal: they cannot be merged.';
    }
    if (e.status === 409 && b.into !== undefined) {
      return b.error?.startsWith('the target')
        ? <>{into.title} is itself queued to be merged into {journalLink(b.into)}. Wait until that merge has run, then try again.</>
        : <>A merge of {from.title} is already queued, into {journalLink(b.into)}. It is not changed here.</>;
    }
    if (e.status === 404 && b.mergedInto !== undefined) {
      return <>One of the journals was merged into {journalLink(b.mergedInto)} already. Reload the page.</>;
    }
    if (e.status === 404) return 'One of the journals does not exist any more. Reload the page.';
    if (e.status === 400) return 'The server refused this merge (a journal cannot be merged into itself).';
  }
  return errMessage(e);
}

/**
 * The works counts when the list the journals came from did not count them: the same-title groups of `duplicates?title=`
 * hold both journals when their titles are alike, which is the usual case of a duplicate.
 */
function useWorks(sides: MergeSide[]): Map<number, number> {
  const titles = [...new Set(sides.filter((x) => x.works === undefined).map((x) => x.title))];
  const found = useQueries({
    queries: titles.map((title) => ({
      queryKey: ['admin', 'duplicates', 'title', title], retry: false, queryFn: () => findAdminDuplicates(title),
    })),
  });
  const known = new Map<number, number>();
  for (const q of found) for (const g of q.data ?? []) for (const x of g.sources) known.set(x.id, x.works);
  for (const x of sides) if (x.works !== undefined) known.set(x.id, x.works);
  return known;
}

function Card({ label, side, works }: { label: 'Removed' | 'Kept'; side: MergeSide; works?: number }) {
  const rows: [string, ReactNode][] = [
    ['Tier', side.tier], ['Status', side.publicationStatus],
    ['ISSNs', side.issns.length ? side.issns.join(', ') : 'none'],
    ['OpenAlex id', side.openalexId ?? 'none'], ['Works', works ?? 'not counted'],
  ];
  return (
    <div role="group" aria-label={label} className={classes.section} style={{ marginTop: 0 }}>
      <h3 style={{ margin: 0 }}>{label}</h3>
      <p><Link to={`/admin/journals/${side.id}`}><strong>{side.title}</strong></Link> <span className={classes.muted}>(id {side.id})</span></p>
      <dl style={{ margin: 0 }}>
        {rows.map(([k, v]) => <div key={k}><dt className={classes.muted} style={{ display: 'inline' }}>{k}: </dt><dd style={{ display: 'inline', margin: 0 }}>{v}</dd></div>)}
      </dl>
    </div>
  );
}

/**
 * The confirmation of a merge: both journals side by side, what stays and what goes, and that it cannot be undone.
 * `from` is merged into `into` (MERGE_SOURCE in the indexer; its works, routes, follows and ISSNs move to `into`).
 */
export function MergeDialog({ from, into, onSwap, onClose }: {
  from: MergeSide; into: MergeSide; onSwap?: () => void; onClose: () => void;
}) {
  const client = useQueryClient();
  const works = useWorks([from, into]);
  const [problem, setProblem] = useState<ReactNode>(null);
  const merge = useMutation({
    mutationFn: () => mergeAdminSource(from.id, into.id),
    onSuccess: () => { setProblem(null); client.invalidateQueries({ queryKey: ['admin'] }); },
    onError: (e) => setProblem(mergeProblem(e, from, into)),
  });
  return (
    <Modal opened onClose={onClose} title="Merge two journals" size="lg">
      <SimpleGrid cols={2} spacing="md">
        <Card label="Removed" side={from} works={works.get(from.id)} />
        <Card label="Kept" side={into} works={works.get(into.id)} />
      </SimpleGrid>
      <Text mt="md">
        The removed journal's works, routes, follows and registrations move to the kept one, which keeps its own title,
        tier, status and disciplines. The removed journal's address then leads to the kept one.
        <strong> This cannot be undone.</strong>
      </Text>
      {problem && <Alert color="red" mt="sm">{problem}</Alert>}
      {merge.isSuccess ? (
        <>
          <Alert mt="sm">Merge queued (task {merge.data.id}). The indexer runs it shortly; the removed journal's page then names the kept one.</Alert>
          <Group mt="md"><Button onClick={onClose}>Close</Button></Group>
        </>
      ) : (
        <Group mt="md">
          <Button color="red" loading={merge.isPending} onClick={() => merge.mutate()}>Merge journals</Button>
          {onSwap && <Button variant="outline" disabled={merge.isPending} onClick={() => { setProblem(null); onSwap(); }}>Keep {from.title} instead</Button>}
          <Button variant="subtle" onClick={onClose}>Cancel</Button>
        </Group>
      )}
    </Modal>
  );
}
