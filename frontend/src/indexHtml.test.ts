import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { DESIGN_ATTR, DESIGN_KEY, DESIGN_PARAM, DESIGN_TAB_KEY } from './design';

const html = readFileSync(resolve(__dirname, '../index.html'), 'utf8');

/** Runs the head script that sets the design, at the address given. */
function runDesignScript(path: string) {
  const code = /<script data-garrulus-design>([\s\S]*?)<\/script>/.exec(html)![1];
  window.history.replaceState(null, '', path);
  new Function(code)();
}

describe('index.html', () => {
  afterEach(() => window.history.replaceState(null, '', '/'));

  it('sets the colour scheme in the head, before the bundle runs', () => {
    const head = html.slice(0, html.indexOf('</head>'));
    expect(head).toMatch(/<script data-mantine-script>[\s\S]*setAttribute\("data-mantine-color-scheme"/);
    // the same default as the provider in main.tsx
    expect(head).toContain(': "auto";');
    expect(html.indexOf('data-mantine-script')).toBeLessThan(html.indexOf('/src/main.tsx'));
  });

  it('sets the visitor\'s design in the head, with the key and attribute of design.ts', () => {
    const head = html.slice(0, html.indexOf('</head>'));
    const script = /<script data-garrulus-design>([\s\S]*?)<\/script>/.exec(head)![1];
    for (const literal of ['"garrulus-design"', '"garrulus-design-tab"', '"data-gr-design"', 'searchParams.has("design")']) {
      expect(script).toContain(literal);
    }
    expect(DESIGN_KEY).toBe('garrulus-design');
    expect(DESIGN_ATTR).toBe('data-gr-design');
    expect(DESIGN_TAB_KEY).toBe('garrulus-design-tab');
    expect(DESIGN_PARAM).toBe('design');
  });

  it('sets the saved design before the bundle runs, Newspaper without one', () => {
    runDesignScript('/work/7');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('newspaper');
    document.documentElement.removeAttribute(DESIGN_ATTR);
    localStorage.setItem(DESIGN_KEY, 'archive');
    runDesignScript('/work/7');
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
  });

  it('shows the design of a link\'s parameter for this tab and takes it out of the address', () => {
    localStorage.setItem(DESIGN_KEY, 'newspaper');
    runDesignScript('/work/7?q=carabus&design=archive#refs');
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
    expect(sessionStorage.getItem(DESIGN_TAB_KEY)).toBe('archive');
    expect(localStorage.getItem(DESIGN_KEY)).toBe('newspaper');
    expect(window.location.pathname + window.location.search + window.location.hash).toBe('/work/7?q=carabus#refs');
  });

  it('keeps a link\'s design for the next page load of the tab', () => {
    sessionStorage.setItem(DESIGN_TAB_KEY, 'newspaper');
    runDesignScript('/source/5');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('newspaper');
  });

  it('accepts the parameter in any case and drops an unknown one', () => {
    localStorage.setItem(DESIGN_KEY, 'archive');
    runDesignScript('/?design=NEWSPAPER');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('newspaper');
    document.documentElement.removeAttribute(DESIGN_ATTR);
    sessionStorage.clear();
    runDesignScript('/?design=blue&q=x');
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
    expect(sessionStorage.getItem(DESIGN_TAB_KEY)).toBeNull();
    expect(window.location.search).toBe('?q=x');
  });
});
