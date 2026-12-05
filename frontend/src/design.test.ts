import { act, renderHook } from '@testing-library/react';
import { DESIGN_ATTR, DESIGN_KEY, getDesign, setDesign, useDesign } from './design';

describe('design', () => {
  it('isArchiveByDefault', () => {
    expect(getDesign()).toBe('archive');
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
  });

  it('keepsTheChoiceInLocalStorageAndOnTheRootElement', () => {
    setDesign('review');
    expect(localStorage.getItem(DESIGN_KEY)).toBe('review');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('review');
    setDesign('archive');
    expect(localStorage.getItem(DESIGN_KEY)).toBeNull();
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
  });

  it('rerendersEveryUserOfTheHook', () => {
    const a = renderHook(() => useDesign());
    const b = renderHook(() => useDesign());
    act(() => a.result.current[1]('review'));
    expect(a.result.current[0]).toBe('review');
    expect(b.result.current[0]).toBe('review');
  });

  it('followsAChoiceMadeInAnotherTab', () => {
    const { result } = renderHook(() => useDesign());
    act(() => {
      localStorage.setItem(DESIGN_KEY, 'review');
      window.dispatchEvent(new StorageEvent('storage', { key: DESIGN_KEY, newValue: 'review' }));
    });
    expect(result.current[0]).toBe('review');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('review');
  });
});
