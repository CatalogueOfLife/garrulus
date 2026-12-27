import { Loader } from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { NavLink, Outlet } from 'react-router-dom';
import { getAdminServices, listAdminTasks } from '../../api';
import { useMe } from '../../auth/useMe';
import { SignInUnknown } from '../../components/SignInUnknown';
import { NotFound, loadFailed } from '../../ui/NotFound';
import classes from './admin.module.css';

const FIVE_MINUTES = 5 * 60_000;

/** What needs a look, beside its page's link: services that are down, tasks that gave up. Nothing while it is not known. */
function DownServices() {
  const q = useQuery({ queryKey: ['admin', 'services'], queryFn: getAdminServices, staleTime: 60_000, refetchInterval: FIVE_MINUTES });
  const down = q.data?.filter((s) => s.state === 'DOWN').length ?? 0;
  return down ? <span className={classes.down}> {down} down</span> : null;
}
function DeadTasks() {
  const q = useQuery({ queryKey: ['admin', 'dead-tasks'], queryFn: () => listAdminTasks({ state: 'DEAD', limit: 1 }),
    staleTime: 60_000, refetchInterval: FIVE_MINUTES });
  return q.data?.total ? <span className={classes.muted}> {q.data.total.toLocaleString('en')}{q.data.totalCapped ? '+' : ''} dead</span> : null;
}

/** The guard and sub-menu of the admin pages: anyone but an admin sees the ordinary "not found" page. */
export function AdminLayout() {
  const me = useMe();
  if (me.isPending) return <Loader size="sm" />;
  if (loadFailed(me)) return <SignInUnknown me={me} />;
  if (!me.data?.admin) return <NotFound title="Page not found">There is nothing at this address.</NotFound>;
  return (
    <div className={classes.admin}>
      <nav className={classes.menu} aria-label="Admin">
        <NavLink to="/admin/journals">Journals</NavLink>
        <NavLink to="/admin/collections">Collections</NavLink>
        <NavLink to="/admin/routes">Routes</NavLink>
        <NavLink to="/admin/layers">Layers</NavLink>
        <NavLink to="/admin/status">Status<DownServices /></NavLink>
        <NavLink to="/admin/tasks">Tasks<DeadTasks /></NavLink>
      </nav>
      <Outlet />
    </div>
  );
}

/** A 403 from an admin call (a session that lost the role): plain text, never a broken page. */
export const NOT_ADMIN = 'You are not an admin.';
