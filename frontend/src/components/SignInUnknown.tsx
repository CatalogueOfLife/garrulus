import { Alert, Button } from '@mantine/core';
import type { useMe } from '../auth/useMe';

/**
 * Shown by the pages for signed-in users when `/api/me` failed (a restart, a lost connection): whether the visitor is
 * signed in is not known, so neither "please sign in" nor "not found" would be true.
 */
export function SignInUnknown({ me }: { me: ReturnType<typeof useMe> }) {
  return (
    <Alert color="gray" title="Could not check whether you are signed in">
      <p>Garrulus did not answer. Try again in a moment.</p>
      <Button size="xs" loading={me.isFetching} onClick={() => me.refetch()}>Try again</Button>
    </Alert>
  );
}
