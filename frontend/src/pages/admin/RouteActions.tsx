import { Button } from '@mantine/core';
import { useMutation } from '@tanstack/react-query';
import {
  deleteAdminRoute, deleteAdminRouteById, setAdminRouteStatus, setAdminRouteStatusById, verifyAdminRoute, verifyAdminRouteById,
  type AdminRoute,
} from '../../api';
import { ConfirmButton } from '../../components/ConfirmButton';

/**
 * Pause, activate, verify again and delete, for one route. Activating a PENDING or BROKEN route skips its check, so it
 * asks first; so does Delete, which for a route Garrulus found itself says it may come back (Pause keeps it out). `onDone` gets a note to show (the check is queued) or nothing (the route changed: refresh). A route without a
 * journal (a publisher feed) is reached by its id alone.
 */
export function RouteActions({ sourceId, route, onDone, onError }: {
  sourceId?: number | null; route: AdminRoute; onDone: (note?: string) => void; onError: (e: unknown) => void;
}) {
  const status = useMutation({
    mutationFn: (s: 'PAUSED' | 'ACTIVE') => (sourceId == null ? setAdminRouteStatusById(route.id, s) : setAdminRouteStatus(sourceId, route.id, s)),
    onSuccess: () => onDone(), onError,
  });
  const verify = useMutation({
    mutationFn: () => (sourceId == null ? verifyAdminRouteById(route.id) : verifyAdminRoute(sourceId, route.id)),
    onSuccess: () => onDone(`The check of route ${route.id} is queued.`), onError,
  });
  const remove = useMutation({
    mutationFn: () => (sourceId == null ? deleteAdminRouteById(route.id) : deleteAdminRoute(sourceId, route.id)),
    onSuccess: () => onDone(), onError,
  });
  const found = route.origin === 'SEED' || route.origin === 'DISCOVERED' || route.origin === 'REGISTERED';
  const unchecked = route.status === 'PENDING' || route.status === 'BROKEN';
  return (
    <>
      {route.status !== 'PAUSED' && <Button size="xs" loading={status.isPending} onClick={() => status.mutate('PAUSED')}>Pause</Button>}
      {unchecked ? (
        <ConfirmButton size="xs" question="Activate without verifying it?" confirmLabel="Yes, activate"
          onConfirm={() => status.mutate('ACTIVE')}>Activate</ConfirmButton>
      ) : route.status !== 'ACTIVE' && <Button size="xs" loading={status.isPending} onClick={() => status.mutate('ACTIVE')}>Activate</Button>}
      <Button size="xs" variant="outline" loading={verify.isPending} onClick={() => verify.mutate()}>Verify again</Button>
      <ConfirmButton size="xs" variant="outline" color="red" loading={remove.isPending} confirmLabel="Yes, delete"
        question={found ? `Delete route ${route.id}? It may be added again by seeding or discovery; Pause keeps it out for good.`
          : `Delete route ${route.id}? This cannot be undone.`}
        onConfirm={() => remove.mutate()}>Delete</ConfirmButton>
    </>
  );
}
