import { useState } from 'react';
import { Alert, Anchor, Button, Loader, Switch, Text } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { ApiError, deleteSubscription, getSubscriptions, newFeedToken, patchSubscription, type Subscription } from '../api';
import { useMe } from '../auth/useMe';
import { CeasedBadge } from '../components/CeasedBadge';
import { ConfirmButton } from '../components/ConfirmButton';
import { FollowDialog } from '../components/FollowButton';
import { SignInUnknown } from '../components/SignInUnknown';
import { EmptyState } from '../ui/EmptyState';
import { loadFailed } from '../ui/NotFound';
import styles from '../ui/pages.module.css';
import { usePageTitle } from '../usePageTitle';

const TYPE_LABEL: Record<Subscription['type'], string> = { TAXON: 'Taxon', SOURCE: 'Journal', NAME: 'Name', TAXGROUP: 'Group', COLLECTION: 'Collection' };
const PART_LABEL: Record<string, string> = { TITLE: 'title', ABSTRACT: 'abstract', BODY: 'full text' };
const targetPath = (s: Subscription) => ({
  TAXON: `/taxon/${encodeURIComponent(s.target)}`,
  SOURCE: `/source/${encodeURIComponent(s.target)}`,
  NAME: `/name/${encodeURIComponent(s.target)}`,
  TAXGROUP: `/?taxgroup=${encodeURIComponent(s.target)}`,
  COLLECTION: `/collection/${encodeURIComponent(s.target)}`,
})[s.type];

export function FollowingPage() {
  usePageTitle('Following');
  const me = useMe();
  const client = useQueryClient();
  const subs = useQuery({ queryKey: ['subscriptions'], queryFn: getSubscriptions, enabled: !!me.data });
  const [editing, setEditing] = useState<Subscription | null>(null);
  // what the last click on Copy feed URL did: without the clipboard the URL is shown to copy by hand
  const [copied, setCopied] = useState<{ id: number; ok: boolean } | null>(null);
  // the change that failed last, shown in its row
  const [failed, setFailed] = useState<{ id: number; error: unknown } | null>(null);
  const report = {
    onMutate: () => setFailed(null),
    onError: (error: unknown, s: Subscription) => setFailed({ id: s.id, error }),
  };
  const refresh = () => client.invalidateQueries({ queryKey: ['subscriptions'] });
  const pause = useMutation({ ...report, mutationFn: (s: Subscription) => patchSubscription(s.id, { paused: !s.paused }), onSuccess: refresh });
  const remove = useMutation({ ...report, mutationFn: (s: Subscription) => deleteSubscription(s.id), onSuccess: refresh });
  // ids whose feed URL was just replaced: the new one is shown until the page is left
  const [renewed, setRenewed] = useState<Set<number>>(new Set());
  const renew = useMutation({
    ...report,
    mutationFn: (s: Subscription) => newFeedToken(s.id),
    onSuccess: (fresh) => {
      client.setQueryData<Subscription[]>(['subscriptions'], (old) => old?.map((s) => (s.id === fresh.id ? fresh : s)));
      setRenewed((r) => new Set(r).add(fresh.id));
      setCopied(null);
      refresh();
    },
  });

  if (me.isPending) return <Loader size="sm" />;
  if (loadFailed(me)) return <SignInUnknown me={me} />;
  if (!me.data) {
    return <Text>Please <Anchor component={Link} to={`/signin?next=${encodeURIComponent('/following')}`}>sign in</Anchor> to see what you follow.</Text>;
  }
  const copy = async (s: Subscription) => {
    try {
      await navigator.clipboard.writeText(s.feedUrl);
      setCopied({ id: s.id, ok: true });
    } catch {
      setCopied({ id: s.id, ok: false });
    }
  };

  return (
    <div>
      <h1 className={styles.pageTitle}>Following</h1>
      {loadFailed(subs) ? <Alert color="red">{(subs.error as Error).message}</Alert>
        : !subs.data ? <Loader size="sm" />
        : subs.data.length === 0 ? (
          <EmptyState title="You follow nothing yet">
            Use the Follow button on a taxon, journal or name page.
          </EmptyState>
        )
        : (
          <ul className={styles.ruled}>
            {subs.data.map((s) => (
              <li key={s.id}>
                <div className={styles.rowLine}>
                  <div>
                    <Anchor component={Link} to={targetPath(s)} underline="hover" className={styles.rowTitle}>{s.label}</Anchor>
                    <p className={styles.rowMeta}>
                      <span>{TYPE_LABEL[s.type]}</span> · <Anchor component={Link} to={`/hits?subscription=${s.id}`} inherit>Hits</Anchor>
                      {s.mentionedIn?.length ? <> · <span>Mentioned in: {s.mentionedIn.map((m) => PART_LABEL[m] ?? m).join(', ')}</span></> : null}
                    </p>
                  </div>
                  <Switch label="Paused" checked={s.paused} onChange={() => pause.mutate(s)} />
                </div>
                {s.type === 'SOURCE' ? <CeasedBadge status={s.publicationStatus} lastIssueYear={s.lastIssueYear} continuedBy={s.continuedBy} /> : null}
                {s.targetStatus === 'MOVED' && s.xrNote ? (
                  <Alert color="gray" mt="xs" role="note" title="This taxon moved">{s.xrNote}</Alert>
                ) : null}
                {s.targetStatus === 'MISSING' ? (
                  <Alert color="gray" mt="xs" role="note" title="This taxon is no longer in the catalogue">
                    {s.xrNote ?? 'It is missing from the latest Catalogue of Life.'}{' '}
                    You can remove this follow with Delete.
                  </Alert>
                ) : null}
                {renewed.has(s.id) ? (
                  <Text size="sm" c="dimmed">New feed URL: <Text span size="sm" ff="monospace">{s.feedUrl}</Text></Text>
                ) : null}
                <div className={styles.actions}>
                  <Button size="xs" onClick={() => setEditing(s)}>Edit</Button>
                  <Button size="xs" onClick={() => copy(s)}>Copy feed URL</Button>
                  <ConfirmButton size="xs" question="The old feed URL stops working."
                    confirmLabel="Make a new URL" loading={renew.isPending && renew.variables?.id === s.id}
                    onConfirm={() => renew.mutate(s)}>
                    New feed URL
                  </ConfirmButton>
                  <ConfirmButton size="xs" variant="outline" color="red" question="Delete this follow?"
                    confirmLabel="Yes, delete" onConfirm={() => remove.mutate(s)}>
                    Delete
                  </ConfirmButton>
                  {copied?.id === s.id && copied.ok ? <Text size="sm" c="dimmed">Copied</Text> : null}
                </div>
                {copied?.id === s.id && !copied.ok ? (
                  <Text size="sm" c="dimmed">Your browser did not allow copying. Feed URL: <Text span size="sm" ff="monospace">{s.feedUrl}</Text></Text>
                ) : null}
                {failed?.id === s.id ? (
                  <Alert color="red" mt="xs">
                    {failed.error instanceof ApiError && failed.error.status === 401
                      ? <>That did not work: you are signed out. <Anchor component={Link} to="/signin?next=%2Ffollowing" inherit>Sign in</Anchor> and try again.</>
                      : `That did not work (${(failed.error as Error).message}). Try again.`}
                  </Alert>
                ) : null}
              </li>
            ))}
          </ul>
        )}
      {editing ? (
        <FollowDialog
          opened onClose={() => setEditing(null)} type={editing.type} target={editing.target} label={editing.label}
          existing={subs.data?.find((s) => s.id === editing.id) ?? editing}
        />
      ) : null}
    </div>
  );
}
