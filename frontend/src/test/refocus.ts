import { act } from '@testing-library/react';
import { focusManager } from '@tanstack/react-query';

/** Leaves the tab and comes back to it: React Query refetches what is stale. */
export async function refocus() {
  await act(async () => { focusManager.setFocused(false); focusManager.setFocused(true); });
  focusManager.setFocused(undefined);
}
