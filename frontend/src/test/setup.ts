import { Blob, File } from 'node:buffer';
import '@testing-library/jest-dom/vitest';
import { afterAll, afterEach, beforeAll, vi } from 'vitest';
import { cleanup } from '@testing-library/react';
import { server } from './server';

// vitest's jsdom environment swaps in jsdom's Blob/File, which Node's native fetch does not
// recognise. Point the globals back at Node's Blob/File plus undici's fetch family (as Blixa does),
// before undici is first imported.
Object.assign(globalThis, { Blob, File });
const { fetch, FormData, Headers, Request, Response } = await import('undici');
Object.assign(globalThis, { fetch, FormData, Headers, Request, Response });

// Mantine calls matchMedia; jsdom doesn't implement it.
Object.defineProperty(window, 'matchMedia', {
  writable: true,
  value: (query: string) => ({
    matches: false,
    media: query,
    onchange: null,
    addListener: vi.fn(),
    removeListener: vi.fn(),
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
    dispatchEvent: vi.fn(),
  }),
});

// jsdom lacks ResizeObserver, used by Mantine.
window.ResizeObserver = class {
  observe() {}
  unobserve() {}
  disconnect() {}
};

window.HTMLElement.prototype.scrollIntoView = vi.fn();
window.scrollTo = vi.fn();

// Node's experimental localStorage warns without --localstorage-file; supply in-memory Storages (sessionStorage too).
function memoryStorage(store: Map<string, string>) {
  return {
    get length() {
      return store.size;
    },
    clear: () => store.clear(),
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => void store.set(k, String(v)),
    removeItem: (k: string) => void store.delete(k),
    key: (i: number) => Array.from(store.keys())[i] ?? null,
  };
}
const store = new Map<string, string>();
const sessionStore = new Map<string, string>();
const local = memoryStorage(store);
const session = memoryStorage(sessionStore);
Object.defineProperty(window, 'localStorage', { writable: true, value: local });
Object.defineProperty(window, 'sessionStorage', { writable: true, value: session });
Object.assign(globalThis, { localStorage: local, sessionStorage: session });

afterEach(() => cleanup());
afterEach(() => store.clear());
afterEach(() => sessionStore.clear());
// the design lives in localStorage, sessionStorage and on <html> (design.ts): each test starts in Archive
afterEach(() => document.documentElement.removeAttribute('data-gr-design'));

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());
