import { useSyncExternalStore } from 'react';

/** The two designs a visitor can choose in the footer: B ("Archive", the default) and C ("Newspaper"). */
export type Design = 'archive' | 'newspaper';

export const DESIGNS: { value: Design; label: string }[] = [
  { value: 'archive', label: 'Archive' },
  { value: 'newspaper', label: 'Newspaper' },
];

/** The localStorage key; index.html reads it too, to set the attribute before the bundle runs. */
export const DESIGN_KEY = 'garrulus-design';
/** The attribute on <html> the tokens of design C hang on (tokens.css). */
export const DESIGN_ATTR = 'data-gr-design';

const listeners = new Set<() => void>();
// the choice when the browser keeps no storage (private mode): it lasts until the page is left
let unstored: Design = 'archive';

function stored(): Design {
  try {
    return window.localStorage.getItem(DESIGN_KEY) === 'newspaper' ? 'newspaper' : 'archive';
  } catch {
    return unstored;
  }
}

function apply(design: Design) {
  if (design === 'newspaper') document.documentElement.setAttribute(DESIGN_ATTR, 'newspaper');
  else document.documentElement.removeAttribute(DESIGN_ATTR);
}

export function getDesign(): Design {
  return stored();
}

export function setDesign(design: Design) {
  try {
    if (design === 'newspaper') window.localStorage.setItem(DESIGN_KEY, design);
    else window.localStorage.removeItem(DESIGN_KEY);
  } catch {
    unstored = design;
  }
  apply(design);
  listeners.forEach((l) => l());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  // another tab chose a design: follow it
  const onStorage = (e: StorageEvent) => {
    if (e.key === DESIGN_KEY || e.key === null) {
      apply(stored());
      listener();
    }
  };
  window.addEventListener('storage', onStorage);
  return () => {
    listeners.delete(listener);
    window.removeEventListener('storage', onStorage);
  };
}

/** The visitor's design and the setter; every user of the hook re-renders when it changes. */
export function useDesign(): [Design, (d: Design) => void] {
  const design = useSyncExternalStore(subscribe, stored, () => 'archive' as Design);
  return [design, setDesign];
}
