import { setupServer } from 'msw/node';

import { http, HttpResponse } from 'msw';
import type { Discipline, TaxGroup, WorkPage, WorkSummary } from '../api';

export const work = (id: number, title: string): WorkSummary => ({
  id, title, year: 2026, authors: ['A. Author'], authorCount: 1, hasActs: false, mainNames: [], titleMentions: [],
  source: { id: 7, title: 'Zootaxa' },
});

export const emptyPage: WorkPage = { total: 0, limit: 20, offset: 0, results: [], facets: {} };

export const taxGroups: TaxGroup[] = [
  { name: 'Animals', parents: [], codes: ['ZOOLOGICAL'], icon: 'https://icons.example/animals.svg' },
  { name: 'Insects', parents: ['Animals'], codes: ['ZOOLOGICAL'], icon: 'https://icons.example/insects.svg' },
];

export const disciplines: Discipline[] = [
  { code: '1103', label: 'Animal Science and Zoology', parent: null, replacedBy: null, sortOrder: 10 },
  { code: '1105', label: 'Ecology, Evolution, Behavior and Systematics', parent: null, replacedBy: null, sortOrder: 20 },
  { code: '1109', label: 'Insect Science', parent: '1103', replacedBy: null, sortOrder: 30 },
  { code: '1110', label: 'Plant Science', parent: null, replacedBy: null, sortOrder: 40 },
  { code: '2303', label: 'Ecology', parent: null, replacedBy: null, sortOrder: 50 },
  { code: '9000', label: 'Old Insects', parent: null, replacedBy: '1109', sortOrder: 60 },
];
export const disciplineHandler = http.get('/api/vocab/discipline', () => HttpResponse.json(disciplines));

export const xrHandler = http.get('/api/xr', () => HttpResponse.json({ key: 316691, alias: 'COL26.10 XR' }));
export const infoHandler = http.get('/api/info', () => HttpResponse.json({ firstYear: 2000 }));
export const taxGroupHandler = http.get('/api/vocab/taxgroup', () => HttpResponse.json(taxGroups));

export const sourcesHandler = (total = 312) =>
  http.get('/api/sources', () => HttpResponse.json({ total, limit: 1, offset: 0, results: [] }));

export const authConfigHandler = (orcid: boolean) =>
  http.get('/api/auth/config', () => HttpResponse.json({ orcid }));
export const signedOut = http.get('/api/me', () => new HttpResponse(null, { status: 401 }));
// like the backend: a new account is on UTC; created long ago, so no time zone is proposed
export const meBody = {
  id: 1, email: 'a@example.org', emailVerified: '2026-01-02T03:04:05Z', orcid: null, displayName: 'A',
  timeZone: 'UTC', digestFrequency: 'DAILY', digestWeekday: 1, digestHour: 7, created: '2026-01-01T00:00:00Z',
};

// defaults: signed out and the taxgroup list, which pages with a Follow button ask for
// the taxon tree before a test asks for one: no taxa (nothing shows)
export const taxonTreeHandler = http.get('/api/stats/taxa', () => HttpResponse.json({ rootId: null, path: [], children: [], childrenTotal: 0 }));
/** The admin Status page's licence pages: none unless a test says otherwise. */
export const licencePagesHandler = http.get('/api/admin/licence-pages', () => HttpResponse.json([]));

/** The collections: none unless a test says otherwise. */
export const collectionsHandler = http.get('/api/collections', () => HttpResponse.json([]));

/** The admin collections: none unless a test says otherwise. */
export const adminCollectionsHandler = http.get('/api/admin/collections', () => HttpResponse.json([]));

/** What the admin sub-menu counts: no service, no dead task unless a test says otherwise. */
const adminServicesHandler = http.get('/api/admin/services', () => HttpResponse.json([]));
const adminTasksHandler = http.get('/api/admin/tasks', () => HttpResponse.json({ total: 0, totalCapped: false, errors: [], items: [] }));

/** The names and taxa beside a text search: none unless a test says otherwise. */
const namesHandler = http.get('/api/names', () => HttpResponse.json([]));
const suggestHandler = http.get('https://api.checklistbank.org/dataset/:key/nameusage/suggest', () => HttpResponse.json([]));

export const server = setupServer(namesHandler, suggestHandler, adminServicesHandler, adminTasksHandler, signedOut, collectionsHandler, adminCollectionsHandler, taxGroupHandler, disciplineHandler, taxonTreeHandler, licencePagesHandler);
