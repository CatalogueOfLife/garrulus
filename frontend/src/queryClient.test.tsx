import { render, screen } from '@testing-library/react';
import { QueryClientProvider, useQuery } from '@tanstack/react-query';
import { createQueryClient } from './queryClient';
import { refocus } from './test/refocus';

function Probe({ k, ask }: { k: string[]; ask: () => Promise<string> }) {
  const q = useQuery({ queryKey: k, queryFn: ask });
  return <p>{q.data}</p>;
}
const show = (k: string[], ask: () => Promise<string>) =>
  render(<QueryClientProvider client={createQueryClient()}><Probe k={k} ask={ask} /></QueryClientProvider>);

describe('createQueryClient', () => {
  it('comingBackToTheTabDoesNotRepeatAFreshRequest', async () => {
    const ask = vi.fn(() => Promise.resolve('works'));
    show(['works'], ask);
    await screen.findByText('works');
    await refocus();
    expect(ask).toHaveBeenCalledTimes(1);
  });
  it('adminPagesAskAgain', async () => {
    const ask = vi.fn(() => Promise.resolve('routes'));
    show(['admin', 'routes'], ask);
    await screen.findByText('routes');
    await refocus();
    expect(ask.mock.calls.length).toBeGreaterThan(1);
  });
});
