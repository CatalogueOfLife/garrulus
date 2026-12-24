import { QueryClient } from '@tanstack/react-query';
import { retryUnlessNotFound } from './ui/NotFound';

/**
 * The app's React Query client. An answer counts as fresh for a minute, so coming back to the tab does not repeat every
 * request of the page; the admin pages show what is running and always ask again.
 */
export function createQueryClient(): QueryClient {
  const client = new QueryClient({ defaultOptions: { queries: { retry: retryUnlessNotFound, staleTime: 60_000 } } });
  client.setQueryDefaults(['admin'], { staleTime: 0 });
  return client;
}
