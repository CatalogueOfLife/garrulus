import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button } from '@mantine/core';
import { getAdminStatus, type AdminStatus } from '../../api';
import classes from './admin.module.css';
import { errMessage, timeText } from './adminUi';

const KEY = ['admin', 'status'];
const FIVE_MINUTES = 5 * 60_000;

/**
 * The indexer's status, shared by the tabs and pages that show it. Its queries scan the task and work tables for
 * seconds, so it is asked every five minutes at most: not when the tab is shown again, nor for every admin tab.
 * `refresh` asks for new figures at once.
 */
export function useAdminStatus(enabled: boolean) {
  const client = useQueryClient();
  const query = useQuery({ queryKey: KEY, queryFn: ({ signal }) => getAdminStatus(false, signal), enabled,
    staleTime: FIVE_MINUTES, refetchInterval: FIVE_MINUTES, refetchOnWindowFocus: false, retry: 1 });
  const refresh = useMutation({
    mutationFn: async () => { await client.cancelQueries({ queryKey: KEY }); return getAdminStatus(true); },
    onSuccess: (d) => client.setQueryData<AdminStatus>(KEY, d),
  });
  return { query, refresh };
}

/** When the shown status was computed, and the button that computes it again. */
export function StatusAge({ status }: { status: ReturnType<typeof useAdminStatus> }) {
  const { query, refresh } = status;
  if (!query.data) return null;
  return (
    <div className={classes.actions}>
      <span className={classes.muted}>As of {timeText(query.data.asOf ?? new Date(query.dataUpdatedAt).toISOString())}</span>
      <Button size="compact-sm" variant="default" loading={refresh.isPending} onClick={() => refresh.mutate()}>Refresh</Button>
      {refresh.isError && <span className={classes.down} role="alert">Could not refresh: {errMessage(refresh.error)}</span>}
    </div>
  );
}
