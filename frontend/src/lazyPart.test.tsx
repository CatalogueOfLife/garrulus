import { Suspense } from 'react';
import { screen } from '@testing-library/react';
import { lazyPart, reloadOnMissingFile } from './lazyPart';
import { renderApp } from './test/render';

const missing = () => {
  const e = new Event('vite:preloadError', { cancelable: true });
  window.dispatchEvent(e);
  return e.defaultPrevented;
};

describe('lazyPart', () => {
  let stop = () => {};
  beforeEach(() => sessionStorage.clear());
  afterEach(() => { stop(); vi.useRealTimers(); });

  it('reloadsOnceForAMissingFileAndNotAgainWhenThatDidNotHelp', () => {
    vi.useFakeTimers();
    const reload = vi.fn();
    stop = reloadOnMissingFile(reload);
    expect(missing()).toBe(true);
    expect(missing()).toBe(false);
    expect(reload).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(61_000); // the next deploy
    expect(missing()).toBe(true);
    expect(reload).toHaveBeenCalledTimes(2);
  });

  it('saysThatAPartCouldNotBeLoadedInsteadOfABlankPage', async () => {
    const Part = lazyPart(() => Promise.reject(new TypeError('Failed to fetch dynamically imported module')));
    renderApp(<><p>Around it</p><Suspense fallback="…"><Part /></Suspense></>);
    expect(await screen.findByText('This page could not be loaded')).toBeInTheDocument();
    expect(screen.getByText('Around it')).toBeInTheDocument();
  });
});
