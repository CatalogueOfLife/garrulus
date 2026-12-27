import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button } from '@mantine/core';
import { getAdminStatus, type AdminStatus } from '../../api';
import classes from './admin.module.css';
import { errMessage, timeText } from './adminUi';

const KEY = ['admin', 'status'];
const FIVE_MINUTES = 5 * 60_000;
const COUNTING = 5_000;

/**
 * The indexer's status, shared by the tabs and pages that show it. It answers at once with the last counts, but has the
 * server take new ones, which scan the task and work tables: asked every five minutes at most, not when the tab is
 * shown again, nor for every admin tab; every five seconds only while the server counts. `refresh` waits for new counts.
 */
export function useAdminStatus(enabled: boolean) {
  const client = useQueryClient();
  const query = useQuery({ queryKey: KEY, queryFn: ({ signal }) => getAdminStatus(false, signal), enabled,
    staleTime: FIVE_MINUTES, refetchInterval: (q) => (q.state.data?.counting ? COUNTING : FIVE_MINUTES),
    refetchOnWindowFocus: false, retry: 1 });
  const refresh = useMutation({
    mutationFn: async () => { await client.cancelQueries({ queryKey: KEY }); return getAdminStatus(true); },
    onSuccess: (d) => client.setQueryData<AdminStatus>(KEY, d),
  });
  return { query, refresh };
}

/** Stands for a table whose counts the server has not taken yet. */
export function NoCounts({ status }: { status: AdminStatus }) {
  return (
    <p className={classes.muted}>{status.counting
      ? 'The server is counting. After a restart this takes a minute or two; the figures appear here by themselves.'
      : 'The server could not count. Refresh to try again.'}</p>
  );
}

/** When the shown counts were taken, whether new ones are on their way, and the button that asks for them. */
export function StatusAge({ status }: { status: ReturnType<typeof useAdminStatus> }) {
  const { query, refresh } = status;
  if (!query.data) return null;
  const { asOf, counting } = query.data;
  const busy = refresh.isPending || !!counting;
  return (
    <div className={classes.actions}>
      {asOf && <span className={classes.muted}>As of {timeText(asOf)}{busy ? ', counting again' : ''}</span>}
      <Button size="compact-sm" variant="default" loading={busy} onClick={() => refresh.mutate()}>Refresh</Button>
      {refresh.isError && <span className={classes.down} role="alert">Could not refresh: {errMessage(refresh.error)}</span>}
    </div>
  );
}
