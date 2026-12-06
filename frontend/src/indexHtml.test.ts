import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { DESIGN_ATTR, DESIGN_KEY } from './design';

describe('index.html', () => {
  it('sets the colour scheme in the head, before the bundle runs', () => {
    const html = readFileSync(resolve(__dirname, '../index.html'), 'utf8');
    const head = html.slice(0, html.indexOf('</head>'));
    expect(head).toMatch(/<script data-mantine-script>[\s\S]*setAttribute\("data-mantine-color-scheme"/);
    // the same default as the provider in main.tsx
    expect(head).toContain(': "auto";');
    expect(html.indexOf('data-mantine-script')).toBeLessThan(html.indexOf('/src/main.tsx'));
  });

  it('sets the visitor\'s design in the head, with the key and attribute of design.ts', () => {
    const html = readFileSync(resolve(__dirname, '../index.html'), 'utf8');
    const head = html.slice(0, html.indexOf('</head>'));
    expect(head).toMatch(/<script data-garrulus-design>[\s\S]*getItem\("garrulus-design"\) === "newspaper"[\s\S]*setAttribute\("data-gr-design", "newspaper"\)/);
    expect(DESIGN_KEY).toBe('garrulus-design');
    expect(DESIGN_ATTR).toBe('data-gr-design');
  });
});
