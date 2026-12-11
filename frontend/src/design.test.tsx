import { act, render, renderHook, screen } from '@testing-library/react';
import type { ReactNode } from 'react';
import { MemoryRouter, useNavigate } from 'react-router-dom';
import { DESIGN_ATTR, DESIGN_KEY, DESIGN_TAB_KEY, getDesign, setDesign, showDesign, useDesign, useDesignParam } from './design';
import { LocationProbe } from './test/render';

describe('design', () => {
  it('isNewspaperByDefault', () => {
    expect(getDesign()).toBe('newspaper');
    // an unknown saved value too
    localStorage.setItem(DESIGN_KEY, 'blue');
    expect(getDesign()).toBe('newspaper');
  });

  it('keepsTheChoiceInLocalStorageAndOnTheRootElement', () => {
    setDesign('newspaper');
    expect(localStorage.getItem(DESIGN_KEY)).toBe('newspaper');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('newspaper');
    setDesign('archive');
    expect(localStorage.getItem(DESIGN_KEY)).toBe('archive');
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
  });

  it('rerendersEveryUserOfTheHook', () => {
    const a = renderHook(() => useDesign());
    const b = renderHook(() => useDesign());
    act(() => a.result.current[1]('newspaper'));
    expect(a.result.current[0]).toBe('newspaper');
    expect(b.result.current[0]).toBe('newspaper');
  });

  it('followsAChoiceMadeInAnotherTab', () => {
    const { result } = renderHook(() => useDesign());
    act(() => {
      localStorage.setItem(DESIGN_KEY, 'newspaper');
      window.dispatchEvent(new StorageEvent('storage', { key: DESIGN_KEY, newValue: 'newspaper' }));
    });
    expect(result.current[0]).toBe('newspaper');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('newspaper');
  });

  it('showsALinksDesignInThisTabWithoutChangingTheSavedChoice', () => {
    localStorage.setItem(DESIGN_KEY, 'newspaper');
    const { result } = renderHook(() => useDesign());
    act(() => showDesign('archive'));
    expect(result.current[0]).toBe('archive');
    expect(getDesign()).toBe('archive');
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
    expect(localStorage.getItem(DESIGN_KEY)).toBe('newspaper');
    expect(sessionStorage.getItem(DESIGN_TAB_KEY)).toBe('archive');
  });

  it('aLinksDesignOutlastsAChoiceMadeInAnotherTab', () => {
    showDesign('newspaper');
    const { result } = renderHook(() => useDesign());
    act(() => {
      localStorage.removeItem(DESIGN_KEY);
      window.dispatchEvent(new StorageEvent('storage', { key: DESIGN_KEY, newValue: null }));
    });
    expect(result.current[0]).toBe('newspaper');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('newspaper');
  });

  it('theVisitorsOwnChoiceEndsALinksDesign', () => {
    showDesign('newspaper');
    setDesign('archive');
    expect(getDesign()).toBe('archive');
    expect(sessionStorage.getItem(DESIGN_TAB_KEY)).toBeNull();
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
  });
});

describe('useDesignParam', () => {
  function Shell({ children }: { children?: ReactNode }) {
    useDesignParam();
    return (
      <>
        {children}
        <LocationProbe />
      </>
    );
  }

  function at(path: string, children?: ReactNode) {
    return render(
      <MemoryRouter initialEntries={[path]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}>
        <Shell>{children}</Shell>
      </MemoryRouter>,
    );
  }

  it('showsTheDesignOfTheParameterAndTakesItOutOfTheAddress', () => {
    localStorage.setItem(DESIGN_KEY, 'newspaper');
    at('/work/7?q=carabus&design=archive#refs');
    expect(getDesign()).toBe('archive');
    expect(localStorage.getItem(DESIGN_KEY)).toBe('newspaper');
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/work\/7\?q=carabus$/);
  });

  it('acceptsTheParameterOnAnyPageAndInAnyCase', () => {
    at('/source/5?design=Newspaper');
    expect(getDesign()).toBe('newspaper');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('newspaper');
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/source\/5$/);
  });

  it('dropsAnUnknownDesignAndKeepsTheVisitors', () => {
    localStorage.setItem(DESIGN_KEY, 'newspaper');
    at('/?design=blue');
    expect(getDesign()).toBe('newspaper');
    expect(sessionStorage.getItem(DESIGN_TAB_KEY)).toBeNull();
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/$/);
  });

  it('readsTheParameterAfterANavigationInsideTheApp', () => {
    let go: (to: string) => void = () => {};
    function Nav() {
      const navigate = useNavigate();
      go = navigate;
      return null;
    }
    at('/', <Nav />);
    expect(getDesign()).toBe('newspaper');
    act(() => go('/name/3?design=archive'));
    expect(getDesign()).toBe('archive');
    expect(screen.getByTestId('location')).toHaveTextContent(/^\/name\/3$/);
  });
});
