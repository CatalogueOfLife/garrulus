import { useEffect, useSyncExternalStore } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';

/**
 * The two designs a visitor can choose in the footer: C ("Newspaper", the default since 2026-12-11) and B ("Archive").
 * The saved choice is the value itself; no value is Newspaper (before that day, no value was Archive, the then default).
 */
export type Design = 'archive' | 'newspaper';

export const DESIGNS: { value: Design; label: string }[] = [
  { value: 'archive', label: 'Archive' },
  { value: 'newspaper', label: 'Newspaper' },
];

/** The localStorage key; index.html reads it too, to set the attribute before the bundle runs. */
export const DESIGN_KEY = 'garrulus-design';
/** The attribute on <html> the tokens of design C hang on (tokens.css). */
export const DESIGN_ATTR = 'data-gr-design';
/**
 * The query parameter any page accepts (`?design=newspaper`): a shared link shows that design in the tab it opens,
 * above the visitor's saved choice, which it never changes. The app's own links never carry it.
 */
export const DESIGN_PARAM = 'design';
/** The sessionStorage key of a link's design; index.html writes it, from the parameter, before the bundle runs. */
export const DESIGN_TAB_KEY = 'garrulus-design-tab';

const listeners = new Set<() => void>();
// the choice when the browser keeps no storage (private mode): it lasts until the page is left
let unstored: Design = 'newspaper';
let unstoredTab: Design | null = null;

/** A design named in any case, else null. */
export function asDesign(value: string | null): Design | null {
  const v = value?.toLowerCase();
  return v === 'newspaper' || v === 'archive' ? v : null;
}

function tabDesign(): Design | null {
  try {
    return asDesign(window.sessionStorage.getItem(DESIGN_TAB_KEY));
  } catch {
    return unstoredTab;
  }
}

function stored(): Design {
  const tab = tabDesign();
  if (tab) return tab;
  try {
    return window.localStorage.getItem(DESIGN_KEY) === 'archive' ? 'archive' : 'newspaper';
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

/** The visitor's own choice: saved for every tab and visit; it ends a link's design in this tab. */
export function setDesign(design: Design) {
  try {
    window.sessionStorage.removeItem(DESIGN_TAB_KEY);
  } catch {
    // no storage: nothing kept
  }
  unstoredTab = null;
  try {
    window.localStorage.setItem(DESIGN_KEY, design);
  } catch {
    unstored = design;
  }
  apply(design);
  listeners.forEach((l) => l());
}

/** A link's design: shown in this tab until it is closed or the visitor chooses, the saved choice untouched. */
export function showDesign(design: Design) {
  try {
    window.sessionStorage.setItem(DESIGN_TAB_KEY, design);
  } catch {
    unstoredTab = design;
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

/**
 * Reads `DESIGN_PARAM` on every address the app shows, also after a navigation inside it, shows its design and
 * takes it out of the address (an unknown value too). index.html does the same for the address a tab opens with.
 */
export function useDesignParam() {
  const location = useLocation();
  const navigate = useNavigate();
  useEffect(() => {
    const params = new URLSearchParams(location.search);
    if (!params.has(DESIGN_PARAM)) return;
    const design = asDesign(params.get(DESIGN_PARAM));
    if (design) showDesign(design);
    params.delete(DESIGN_PARAM);
    const search = params.toString();
    navigate({ pathname: location.pathname, search: search ? `?${search}` : '', hash: location.hash },
      { replace: true, state: location.state });
  }, [location, navigate]);
}

/** The visitor's design and the setter; every user of the hook re-renders when it changes. */
export function useDesign(): [Design, (d: Design) => void] {
  const design = useSyncExternalStore(subscribe, stored, () => 'newspaper' as Design);
  return [design, setDesign];
}
