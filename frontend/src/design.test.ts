import { act, renderHook } from '@testing-library/react';
import { DESIGN_ATTR, DESIGN_KEY, getDesign, setDesign, useDesign } from './design';

describe('design', () => {
  it('isArchiveByDefault', () => {
    expect(getDesign()).toBe('archive');
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
  });

  it('keepsTheChoiceInLocalStorageAndOnTheRootElement', () => {
    setDesign('newspaper');
    expect(localStorage.getItem(DESIGN_KEY)).toBe('newspaper');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('newspaper');
    setDesign('archive');
    expect(localStorage.getItem(DESIGN_KEY)).toBeNull();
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
});
