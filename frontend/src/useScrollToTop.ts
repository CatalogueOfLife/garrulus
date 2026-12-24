import { useEffect, useRef } from 'react';
import { useLocation, useNavigationType } from 'react-router-dom';

/**
 * A link to another page and a step to another page of a list start at the top, with the keyboard's and the screen
 * reader's focus on the main content; the router itself leaves both where they were. A filter keeps its place, also when
 * it goes back to the first page of a list, and so do Back and Forward, whose position the browser restores.
 */
export function useScrollToTop() {
  const { pathname, search, hash } = useLocation();
  const type = useNavigationType();
  const last = useRef({ pathname, page: '', filters: '' });
  const params = new URLSearchParams(search);
  const page = params.get('offset') ?? params.get('page') ?? '';
  params.delete('offset');
  params.delete('page');
  const filters = params.toString();
  useEffect(() => {
    const was = last.current;
    last.current = { pathname, page, filters };
    const moved = was.pathname !== pathname || (was.page !== page && was.filters === filters);
    // an anchor (/about#names) is scrolled to by its page
    if (!moved || type === 'POP' || hash) return;
    window.scrollTo(0, 0);
    const main = document.querySelector('main');
    main?.setAttribute('tabindex', '-1');
    main?.focus({ preventScroll: true });
  }, [pathname, page, filters, type, hash]);
}
