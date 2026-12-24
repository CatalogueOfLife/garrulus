import { lazy, type ComponentType } from 'react';
import { Alert } from '@mantine/core';

const KEY = 'garrulus-reloaded-at';
const A_MINUTE = 60_000;

/**
 * After a deploy an open tab asks for a file the server no longer has: load the page again, which brings the new names.
 * Once a minute at most, and never without the storage that remembers it: a file that stays missing must not reload forever.
 */
export function reloadOnMissingFile(reload: () => void = () => window.location.reload()): () => void {
  const onError = (e: Event) => {
    try {
      if (Date.now() - Number(sessionStorage.getItem(KEY) ?? 0) < A_MINUTE) return;
      sessionStorage.setItem(KEY, String(Date.now()));
    } catch {
      return;
    }
    e.preventDefault(); // Vite then gives the import no module instead of an error; lazyPart waits for the reload
    reload();
  };
  window.addEventListener('vite:preloadError', onError);
  return () => window.removeEventListener('vite:preloadError', onError);
}

const NotLoaded = () => (
  <Alert color="red" title="This page could not be loaded">Garrulus may just have been updated, or the connection failed. Reload the page to try again.</Alert>
);

/** A part of the app in a file of its own. When the file cannot be loaded, its place says so and the rest of the page stays. */
export const lazyPart = (load: () => Promise<{ default: ComponentType } | undefined>) => lazy(() => load().then(
  (m) => m ?? new Promise<never>(() => {}),
  () => ({ default: NotLoaded }),
));
