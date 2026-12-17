import { useEffect, useState } from 'react';
import { Alert, Button } from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { listLicencePages, type LicencePage } from '../../api';
import classes from './admin.module.css';
import { QueryState } from './adminUi';
import { POLL_MS } from './AdminLookupPage';
import { HistoryDialog, LicencePageDialog, ReviewDialog, outcomeWord, useRemove } from './LicencePageDialog';

type Dialog =
  | { kind: 'map'; url: string }
  | { kind: 'edit'; page: LicencePage }
  | { kind: 'review'; page: LicencePage }
  | { kind: 'history'; page: LicencePage };

const needsReview = (p: LicencePage) => Boolean(p.lastCheckText) && (p.state === 'SUSPENDED'
  || p.lastCheckOutcome === 'CHANGED' || p.lastCheckOutcome === 'NO_POLICY' || p.lastCheckOutcome === 'UNREACHABLE');
const badOutcome = (p: LicencePage) => p.lastCheckOutcome === 'CHANGED' || p.lastCheckOutcome === 'NO_POLICY'
  || p.lastCheckOutcome === 'UNREACHABLE';

function Row({ p, open }: { p: LicencePage; open: (d: Dialog) => void }) {
  const [problem, setProblem] = useState<string | null>(null);
  const remove = useRemove(p, () => setProblem(null), setProblem);
  return (
    <tr data-testid="licence-page-row" title={p.readUrl}>
      <td className={classes.mono}>{p.pageKey}</td>
      <td>{p.code}</td>
      <td>{p.state === 'SUSPENDED' ? <span className={classes.flagRed}>SUSPENDED</span> : 'active'}</td>
      <td>{p.confirmedAt?.slice(0, 10) ?? ''} {p.confirmedBy ?? ''}</td>
      <td>{p.lastCheckAt?.slice(0, 10) ?? ''}{' '}
        {badOutcome(p) ? <span className={classes.flagRed}>{outcomeWord(p.lastCheckOutcome)}</span> : outcomeWord(p.lastCheckOutcome)}
        {p.unreachableSince && <> since {p.unreachableSince.slice(0, 10)}</>}</td>
      <td>
        <div className={classes.actions}>
          {needsReview(p) && <Button size="compact-xs" onClick={() => open({ kind: 'review', page: p })}>Review</Button>}
          <Button size="compact-xs" variant="default" onClick={() => open({ kind: 'edit', page: p })}>Edit</Button>
          <Button size="compact-xs" variant="default" onClick={() => open({ kind: 'history', page: p })}>History</Button>
          <Button size="compact-xs" variant="default" disabled={remove.isPending} onClick={() => remove.mutate()}>Remove</Button>
        </div>
        {problem && <Alert color="red">{problem}</Alert>}
      </td>
    </tr>
  );
}

/**
 * Journal policy pages mapped to a licence code (docs/content.md, "Licence pages"), above the unmapped values. A page
 * the monthly check found changed, without policy or unreachable is suspended (its works' full text is withheld) until
 * an admin reviews it. `mapUrl` opens the map dialog for an unmapped value ("Map" there); `onMapClosed` clears it.
 */
export function LicencePagesSection({ mapUrl, onMapClosed, pollMs = POLL_MS }: {
  mapUrl?: string | null; onMapClosed?: () => void; pollMs?: number;
}) {
  const q = useQuery({ queryKey: ['admin', 'licence-pages'], queryFn: listLicencePages });
  const [dialog, setDialog] = useState<Dialog | null>(null);
  useEffect(() => {
    if (mapUrl) setDialog({ kind: 'map', url: mapUrl });
  }, [mapUrl]);
  const close = () => {
    if (dialog?.kind === 'map') onMapClosed?.();
    setDialog(null);
  };
  return (
    <section className={classes.section}>
      <h2>Licence pages</h2>
      <p className={classes.muted}>Journal policy pages deposited as an article's licence, mapped to the licence they grant.
        The indexer reads them again each month; a page whose policy changed is suspended (its works' full text is
        withheld) until you review it.</p>
      <div className={classes.actions}>
        <Button size="compact-sm" onClick={() => setDialog({ kind: 'map', url: '' })}>Map a page</Button>
      </div>
      <QueryState query={q}>
        {q.data && (q.data.length === 0 ? <p className={classes.muted}>No pages mapped.</p> : (
          <div className={classes.tableWrap}><table className={classes.table}>
            <thead><tr><th>Page</th><th>Code</th><th>State</th><th>Confirmed</th><th>Last check</th><th /></tr></thead>
            <tbody>{q.data.map((p) => <Row key={p.pageKey} p={p} open={setDialog} />)}</tbody>
          </table></div>
        ))}
      </QueryState>
      {dialog?.kind === 'map' && <LicencePageDialog key={dialog.url} url={dialog.url} onClose={close} pollMs={pollMs} />}
      {dialog?.kind === 'edit' && <LicencePageDialog page={dialog.page} onClose={close} pollMs={pollMs} />}
      {dialog?.kind === 'review' && (
        <ReviewDialog page={dialog.page} onClose={close} onEdit={() => setDialog({ kind: 'edit', page: dialog.page })} />
      )}
      {dialog?.kind === 'history' && <HistoryDialog page={dialog.page} onClose={close} />}
    </section>
  );
}
