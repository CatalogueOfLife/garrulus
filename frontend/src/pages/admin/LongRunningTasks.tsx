import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { listAdminTasks } from '../../api';
import classes from './admin.module.css';
import { timeText } from './adminUi';
import { PayloadLinks, taskLink } from './AdminTasksPage';
import { seconds } from './adminTables';

const HOUR = 3_600_000;
const POLL_MS = 60_000;

/**
 * The running tasks that started more than an hour ago, longest first; nothing when there are none, or when the list
 * cannot be had. A note, not an alarm: a harvest or an import may rightly take hours, a hanging task looks the same.
 */
export function LongRunningTasks() {
  // running tasks are never more than the indexer has workers
  const q = useQuery({ queryKey: ['admin', 'tasks', 'running'], queryFn: () => listAdminTasks({ state: 'RUNNING', limit: 500 }),
    refetchInterval: POLL_MS });
  const now = Date.now();
  const long = (q.data?.items ?? []).filter((t) => t.started && now - Date.parse(t.started) > HOUR)
    .sort((a, b) => Date.parse(a.started!) - Date.parse(b.started!));
  if (long.length === 0) return null;
  return (
    <section className={classes.section} aria-label="Tasks running for over an hour">
      <h2>{long.length === 1 ? '1 task has' : `${long.length} tasks have`} been running for over an hour</h2>
      <p className={classes.muted}>A harvest or an import may take hours. Several of one type with the same start are more
        likely to hang: a restart of the indexer queues them again.</p>
      <div className={classes.tableWrap}><table className={classes.table}>
        <thead><tr><th className={classes.num}>Id</th><th>Type</th><th>About</th><th>Started</th><th className={classes.num}>Running for</th></tr></thead>
        <tbody>{long.map((t) => (
          <tr key={t.id}><td className={classes.num}>{t.id}</td>
            <td><Link to={taskLink(t.type, 'RUNNING')}>{t.type}</Link><div className={classes.muted}>{t.priority}</div></td>
            <td><div className={classes.mono}>{JSON.stringify(t.payload)}</div><PayloadLinks t={t} /></td>
            <td className={classes.time}><time dateTime={t.started!} title={t.started!}>{timeText(t.started)}</time></td>
            <td className={classes.num}>{seconds((now - Date.parse(t.started!)) / 1000)}</td></tr>))}</tbody>
      </table></div>
    </section>
  );
}
