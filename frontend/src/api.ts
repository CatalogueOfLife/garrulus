// Typed client of the public Garrulus API; the types follow web/.../static/api/openapi.yaml.

/** How taxonomic a followed journal is, measured by the indexer; a journal with none measured has no level. */
export type JournalLevel = 'TAXONOMIC' | 'SPECIES' | 'BROAD';
/** The level an admin may pin: the measured ones and NONE (a journal measured as having no names). */
export type AdminLevel = JournalLevel | 'NONE';
export type Tier = 'FOLLOWED' | 'CANDIDATE' | 'EXCLUDED';
export type OaModel = 'DIAMOND' | 'GOLD' | 'HYBRID' | 'CLOSED';
export type FacetName = 'code' | 'taxgroup' | 'level' | 'year' | 'source' | 'hasActs' | 'hasNames' | 'language' | 'mentionedIn';

/** The taxgroup filter value for works none of whose main subjects has a group; the facet counts them under ''. */
export const TAXGROUP_NONE = 'none';
export const TAXGROUP_NONE_LABEL = 'Unknown';

export interface Error400 {
  status: number;
  error: string;
}

export class ApiError extends Error {
  readonly status: number;
  /** The parsed JSON body of the error response, when there was one. */
  readonly body?: unknown;
  constructor(status: number, message: string, body?: unknown) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.body = body;
  }
}

export interface TaxonRef { id?: string | null; name?: string | null; rank?: string | null }
export interface SourceRef { id: number; title: string }
export interface NameRef {
  id: number;
  name: string;
  placementMethod: 'MATCH' | 'GENUS' | 'VERBATIM_CONTEXT' | 'NONE';
  usageId?: string | null;
  kind?: string | null;
  rank?: string | null;
  usageRank?: string | null;
  actTypes?: string[];
}
export interface WorkSummary {
  id: number;
  doi?: string | null;
  title?: string | null;
  year?: number | null;
  publicationDate?: string | null;
  source?: SourceRef | null;
  authors: string[];
  authorCount: number;
  textLevel?: 'FULLTEXT' | 'ABSTRACT_ONLY' | 'TITLE_ONLY' | 'NO_TEXT' | null;
  hasActs: boolean;
  mainNames: NameRef[];
  volume?: string | null;
  issue?: string | null;
  pages?: string | null;
  /** Offsets in Unicode code points into `title`. */
  titleMentions?: MentionSpan[];
  language?: string | null;
  titleLang?: string | null;
  titleEn?: string | null;
  titleEnKind?: 'PARALLEL' | 'MACHINE' | null;
  /** The groups of the main subjects with their ancestors, sorted by name. */
  taxgroups?: string[];
}
export interface FacetCount { value: string; count: number }
export interface WorkPage {
  total: number;
  limit: number;
  offset: number;
  results: WorkSummary[];
  facets: Partial<Record<FacetName, FacetCount[]>>;
}
export interface Author { name: string; orcid?: string | null }
export interface NameDetail {
  id: number;
  name: string;
  kind: string;
  rank?: string | null;
  placementMethod: string;
  usageId?: string | null;
  usageName?: string | null;
  usageRank?: string | null;
  usageStatus?: string | null;
  code?: string | null;
  taxgroup?: string | null;
  salience: number;
  mainSubject: boolean;
  onlyReference: boolean;
  mentionCount: number;
  actTypes: string[];
  bestSnippet: string;
  classification: TaxonRef[];
  inTitle?: boolean;
  inAbstract?: boolean;
  inHeading?: boolean;
  /** Mentions in body text, headings aside. */
  bodyCount?: number;
}
export interface MentionSpan {
  id: number;
  nameId: number;
  startCp: number;
  endCp: number;
  verbatim: string;
  actType?: string | null;
}
/** A nomenclatural act marker ("sp. nov.") in a text, belonging to the name span mentionId (code points). */
export interface ActSpan {
  mentionId: number;
  startCp: number;
  endCp: number;
  actType: string;
}
export interface TextBlock {
  id: string;
  type: string;
  level: number;
  sectionPath: string[];
  text: string;
  mentions: MentionSpan[];
  acts?: ActSpan[];
}
/** A bit of the body text around the first mention of a name; mentions mark it (code points into text). */
export interface Snippet {
  nameId: number;
  blockType: string;
  text: string;
  mentions: MentionSpan[];
  acts?: ActSpan[];
}
/** One ranked name of a verbatim classification; rank is upper case (ORDER, FAMILY, ...). */
export interface RankedName { rank: string; name: string }
export interface Context {
  localId: string;
  verbatim: string;
  /** Highest first. */
  ranks: RankedName[];
  scope: string;
  blockId: string;
  untilBlockId?: string | null;
}
/** A stored version of a title or abstract; MACHINE is a machine translation, never the original. */
export interface TextVersion { lang: string; kind: 'ORIGINAL' | 'PARALLEL' | 'MACHINE'; text: string; model?: string | null }
/** An external identifier; url is null for a scheme without a page. */
export interface IdentifierLink { scheme: string; label: string; value: string; url?: string | null }
/** One harvest layer that saw a work: when, where its record is (null without a page) and what it gave. */
export interface ProvenanceLayer {
  layer: string;
  label: string;
  firstSeen: string;
  url?: string | null;
  roles: Array<'metadata' | 'abstract' | 'fulltext'>;
}
/** Where a work came from; abstract and fulltext name a source that is no layer (a top-up, a content route). */
export interface Provenance { layers: ProvenanceLayer[]; abstract?: string | null; fulltext?: string | null }
export interface LanguageYear { language: string; year: number; works: number }

/** A taxon of the taxon tree; `id` null is the shared root "All", `works` null where it has none in scope. */
export interface TaxonCount { id: string | null; name: string; rank: string | null; works: number | null }
/** `/api/stats/taxa`: the path from the lowest common root to the focus, and the focus's children (most papers first). */
export interface TaxonTree { rootId: string | null; path: TaxonCount[]; children: TaxonCount[]; childrenTotal: number }
export interface WorkDetail {
  id: number;
  identifiers?: IdentifierLink[];
  provenance?: Provenance | null;
  languageSource?: string | null;
  titleLang?: string | null;
  abstractLang?: string | null;
  titles?: TextVersion[];
  abstracts?: TextVersion[];
  doi?: string | null;
  title?: string | null;
  year?: number | null;
  publicationDate?: string | null;
  source?: SourceRef | null;
  authors: Author[];
  volume?: string | null;
  issue?: string | null;
  pages?: string | null;
  titleMentions?: MentionSpan[];
  language?: string | null;
  type?: string | null;
  oaStatus?: string | null;
  bestOaUrl?: string | null;
  /** Paragraphs separated by a blank line. */
  abstract?: string | null;
  /** Code points into abstract. */
  abstractMentions?: MentionSpan[];
  /** The act markers of abstractMentions, code points into abstract. */
  abstractActs?: ActSpan[];
  licence?: string | null;
  retained: boolean;
  textLevel?: string | null;
  hasActs: boolean;
  codes: string[];
  taxgroups: string[];
  names: NameDetail[];
  contexts: Context[];
  text?: TextBlock[] | null;
  /** One per name found in the body text, never the title or abstract; empty when text is served. */
  snippets?: Snippet[];
}
export interface NameHit { id: number; name: string; kind: string; rank?: string | null; works: number }
export interface NameMatch {
  usageId?: string | null;
  usageName?: string | null;
  rank?: string | null;
  status?: string | null;
  acceptedId?: string | null;
  classification: TaxonRef[];
}
export interface NameFull {
  id: number;
  name: string;
  kind: string;
  rank?: string | null;
  match?: NameMatch | null;
  timeline: { year: number; works: number }[];
  firstAppearance?: { workId: number; title?: string | null; publicationDate?: string | null } | null;
}
export interface TaxonStats {
  taxonId: string;
  total: number;
  mainSubjectTotal: number;
  years: { year: number; works: number; mainSubjectWorks: number }[];
  languages?: LanguageYear[];
}
export interface SourceRef { id: number; title: string }
export type PublicationStatus = 'ACTIVE' | 'CEASED';
export interface SourceItem {
  id: number;
  title: string;
  publisher?: string | null;
  publicationStatus?: PublicationStatus;
  ceasedReason?: 'STOPPED' | 'TITLE_CHANGE' | 'MERGED' | 'UNKNOWN' | null;
  lastIssueYear?: number | null;
  /** The followed journal that continues a ceased one; only when that journal is public. */
  continuedBy?: SourceRef | null;
  level?: JournalLevel | null;
  primarySubfield?: string | null;
  subfields: string[];
  taxgroups: string[];
  codes: string[];
  oaModel?: OaModel | null;
  country?: string | null;
  /** Species-level names per work, the figure the level was measured from. */
  speciesPerWork?: number | null;
  actShare?: number | null;
  worksPerYear?: number | null;
}
/** A collection of journals: CURATED by an admin, or DOMAIN (the journals of one publisher website). */
export interface Collection {
  slug: string;
  kind: 'CURATED' | 'DOMAIN';
  domain?: string | null;
  title: string;
  description?: string | null;
  homepage?: string | null;
  /** The public member journals. */
  journals: number;
}
export interface CollectionDetail extends Collection { journalIds: number[] }
export interface CollectionRef { slug: string; title: string }
export interface SourcePage { total: number; limit: number; offset: number; results: SourceItem[] }
export interface SourceDetail extends SourceItem {
  issnL?: string | null;
  /** The journal's own website, an http(s) URL. */
  homepage?: string | null;
  taxgroupShares?: Record<string, number> | null;
  years: { year: number; works: number }[];
  recentWorks: WorkSummary[];
  identifiers?: IdentifierLink[];
  languages?: LanguageYear[];
  /** The collections the journal is a member of, by title. */
  collections?: CollectionRef[];
}
export interface TaxGroup { name: string; parents: string[]; codes: string[]; icon: string }
export interface Discipline {
  code: string;
  label: string;
  parent?: string | null;
  /** A retired discipline names the one that replaces it. */
  replacedBy?: string | null;
  sortOrder: number;
}
export interface Xr { key: number; alias: string }

/** The search filters; the names are those of the URL query string and of the API. */
export interface WorkFilter {
  taxon?: string;
  name?: string;
  code?: string;
  taxgroup?: string;
  subfield?: string;
  tier?: string;
  oa?: string;
  country?: string;
  source?: string;
  /** A collection slug: the works of its member journals. */
  collection?: string;
  yearFrom?: string;
  yearTo?: string;
  hasActs?: string;
  /**
   * `true`: works with a scientific name to show; `false`: works without one. The search page lists named works by
   * default, so its address leaves this out for them and says `all` for every work ({@link withNamedDefault}).
   */
  hasNames?: string;
  /** `true`: works naming a species or below in the title or abstract (as the journal levels count). */
  hasSpecies?: string;
  actType?: string;
  mainSubjectOnly?: string;
  q?: string;
  limit?: string;
  offset?: string;
  /** Repeatable: TITLE, ABSTRACT, BODY (empty: anywhere). */
  mentionedIn?: string[];
  /** Repeatable: ISO 639-1 codes of the decided language; `none` selects works without a decision. */
  language?: string[];
  /** Repeatable: exact journal levels (TAXONOMIC, SPECIES, BROAD), OR-ed; `none` selects journals without a level. */
  level?: string[];
}

export type MentionedIn = 'TITLE' | 'ABSTRACT' | 'BODY';
export const LIST_KEYS = ['mentionedIn', 'language', 'level'] as const;

export const FILTER_KEYS: (Exclude<keyof WorkFilter, 'mentionedIn' | 'language' | 'level'>)[] = [
  'taxon', 'name', 'code', 'taxgroup', 'subfield', 'oa', 'country', 'source', 'collection',
  'yearFrom', 'yearTo', 'hasActs', 'hasNames', 'hasSpecies', 'actType', 'mainSubjectOnly', 'q', 'limit', 'offset',
];

/** The value of `hasNames` in the search page's address that lists every work, named or not. */
export const ALL_WORKS = 'all';

/**
 * The search page's filter as the API takes it: no `hasNames` (the page's default) asks for named works, `all` for
 * every work.
 */
export function withNamedDefault(filter: WorkFilter): WorkFilter {
  const v = filter.hasNames;
  return { ...filter, hasNames: v === undefined || v === '' ? 'true' : v === ALL_WORKS ? undefined : v };
}

/** Whether the search page's filter lists only named works (the default). */
export function namedOnly(filter: WorkFilter): boolean {
  return withNamedDefault(filter).hasNames === 'true';
}

export function filterFromParams(params: URLSearchParams): WorkFilter {
  const f: WorkFilter = {};
  for (const k of FILTER_KEYS) {
    const v = params.get(k);
    if (v) f[k] = v;
  }
  for (const k of LIST_KEYS) {
    const v = params.getAll(k).filter(Boolean);
    if (v.length) f[k] = v;
  }
  return f;
}

export function filterToParams(filter: WorkFilter): URLSearchParams {
  const p = new URLSearchParams();
  for (const k of FILTER_KEYS) {
    const v = filter[k];
    if (v !== undefined && v !== '') p.set(k, v);
  }
  for (const k of LIST_KEYS) for (const v of filter[k] ?? []) p.append(k, v);
  return p;
}

/** A signal (React Query's) ends the request once nobody waits for its answer. */
async function getJson<T>(url: string, signal?: AbortSignal): Promise<T> {
  const res = await fetch(url, { headers: { Accept: 'application/json' }, signal });
  if (!res.ok) {
    let msg = `Request failed (${res.status})`;
    try {
      const body = (await res.json()) as Partial<Error400>;
      if (body.error) msg = body.error;
    } catch {
      /* not JSON */
    }
    throw new ApiError(res.status, msg);
  }
  return (await res.json()) as T;
}

export function searchWorks(filter: WorkFilter, facets: FacetName[] = [], signal?: AbortSignal): Promise<WorkPage> {
  const p = filterToParams(filter);
  for (const f of facets) p.append('facet', f);
  return getJson<WorkPage>(`/api/works?${p}`, signal);
}
export const getWork = (id: number | string) => getJson<WorkDetail>(`/api/works/${encodeURIComponent(id)}`);
export const getName = (id: number | string) => getJson<NameFull>(`/api/names/${encodeURIComponent(id)}`);
export const searchNames = (q: string, limit = 10, signal?: AbortSignal) =>
  getJson<NameHit[]>(`/api/names?${new URLSearchParams({ q, limit: String(limit) })}`, signal);
export function getTaxonTree(q: { taxon?: string; source?: string; collection?: string; yearFrom?: string; yearTo?: string; acts?: boolean; all?: boolean }, signal?: AbortSignal) {
  const p = new URLSearchParams();
  for (const k of ['taxon', 'source', 'collection', 'yearFrom', 'yearTo'] as const) if (q[k]) p.set(k, q[k]!);
  // papers with an act on a name of each taxon (the works filter hasActs with a taxon counts the same)
  if (q.acts) p.set('hasActs', 'true');
  if (q.all) p.set('all', 'true');
  return getJson<TaxonTree>(`/api/stats/taxa?${p}`, signal);
}
export const getTaxonStats = (id: string) => getJson<TaxonStats>(`/api/taxa/${encodeURIComponent(id)}/stats`);
export const getDisciplines = () => getJson<Discipline[]>('/api/vocab/discipline');
export const getSource = (id: number | string) => getJson<SourceDetail>(`/api/sources/${encodeURIComponent(id)}`);
export const listSources = (params: { q?: string; level?: string; collection?: string; limit?: number; offset?: number } = {}, signal?: AbortSignal) => {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) if (v !== undefined && v !== '') p.set(k, String(v));
  return getJson<SourcePage>(`/api/sources?${p}`, signal);
};
export const listCollections = (kind?: Collection['kind']) =>
  getJson<Collection[]>(kind ? `/api/collections?${new URLSearchParams({ kind })}` : '/api/collections');
export const getCollection = (slug: string) => getJson<CollectionDetail>(`/api/collections/${encodeURIComponent(slug)}`);
export const getXr = () => getJson<Xr>('/api/xr');
/** Facts about the service: the first publication year it keeps (garrulus.first-year). */
export interface Info { firstYear: number }
export const getInfo = () => getJson<Info>('/api/info');
export const getTaxGroups = () => getJson<TaxGroup[]>('/api/vocab/taxgroup');

export const CLB_BASE = 'https://api.checklistbank.org';

export interface TaxonSuggestion {
  match: string;
  context?: string;
  usageId: string;
  rank?: string;
  status?: string;
  suggestion: string;
}

/** The browser calls the CLB suggest API directly, in the pinned XR dataset. */
export function suggestTaxa(xrKey: number, q: string, signal?: AbortSignal): Promise<TaxonSuggestion[]> {
  return getJson<TaxonSuggestion[]>(`${CLB_BASE}/dataset/${xrKey}/nameusage/suggest?${new URLSearchParams({ q })}`, signal);
}

export interface ClbTaxon {
  id: string;
  label?: string;
  status?: string;
  parentId?: string | null;
  name: { scientificName: string; rank?: string };
}
export interface ClbClassificationItem { id: string; name: string; rank?: string; label?: string }

/** The taxon header, straight from CLB in the pinned XR dataset. */
export const getClbTaxon = (xrKey: number, id: string) =>
  getJson<ClbTaxon>(`${CLB_BASE}/dataset/${xrKey}/taxon/${encodeURIComponent(id)}`);
export interface ClbUsage extends ClbTaxon { accepted?: ClbTaxon | null }
/** Any name usage, synonyms too (which `getClbTaxon` answers with 404), with a synonym's accepted taxon. */
export const getClbUsage = (xrKey: number, id: string) =>
  getJson<ClbUsage>(`${CLB_BASE}/dataset/${xrKey}/nameusage/${encodeURIComponent(id)}`);
/** The classification of a taxon, root first. */
export const getClbClassification = (xrKey: number, id: string) =>
  getJson<ClbClassificationItem[]>(`${CLB_BASE}/dataset/${xrKey}/taxon/${encodeURIComponent(id)}/classification`);

// ---- accounts ----

export type DigestFrequency = 'DAILY' | 'WEEKLY' | 'OFF';
export interface Me {
  id: number;
  email?: string | null;
  /** When the address was verified (ISO instant); null without a verified address. */
  emailVerified: string | null;
  orcid?: string | null;
  displayName?: string | null;
  /** An IANA zone; new accounts start on UTC. */
  timeZone: string;
  digestFrequency: DigestFrequency;
  digestWeekday: number;
  digestHour: number;
  /** When the account was created (ISO instant). */
  created: string;
  /** Signed in through ORCID with an iD on the admin list. */
  admin?: boolean;
}
export interface MePatch {
  displayName?: string | null;
  timeZone?: string;
  digestFrequency?: DigestFrequency;
  digestWeekday?: number;
  digestHour?: number;
}
export interface SubscriptionFilters {
  code?: string; taxgroup?: string; subfield?: string; level?: string; oa?: string; country?: string;
}
export interface Subscription {
  id: number;
  type: 'TAXON' | 'SOURCE' | 'NAME' | 'TAXGROUP' | 'COLLECTION';
  target: string;
  label: string;
  mainSubjectOnly: boolean;
  newNamesOnly: boolean;
  includeAbstractOnly: boolean;
  includeReferences: boolean;
  filters: SubscriptionFilters;
  sinceYear?: number | null;
  /** Empty or missing: the names count anywhere in the work. */
  mentionedIn?: MentionedIn[];
  paused: boolean;
  feedUrl: string;
  created: string;
  /** MOVED or MISSING after an XR switch; xrNote is the line to show, previousTarget the id before a move. */
  targetStatus: 'OK' | 'MOVED' | 'MISSING';
  xrNote?: string | null;
  previousTarget?: string | null;
  /** SOURCE follows only. */
  publicationStatus?: PublicationStatus | null;
  lastIssueYear?: number | null;
  continuedBy?: SourceRef | null;
}
/** A name of a hit's snapshot. */
export interface HitName {
  nameStringId?: number;
  name: string;
  actTypes?: string[];
  mainSubject?: boolean;
  placement?: string;
}
export interface Hit {
  id: number;
  kind: 'ARTICLE' | 'NEW_NAMES';
  names: HitName[];
  subscriptionId: number;
  subscriptionLabel?: string | null;
  created: string;
  work?: WorkSummary | null;
}
export type EmailOutcome = 'SET' | 'MERGED' | 'REFUSED_OTHER_ORCID';

function xsrfToken(): string | null {
  const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]*)/);
  return m ? decodeURIComponent(m[1]) : null;
}

/** A non-GET request: sends the XSRF header from the cookie and the session cookie; JSON in and out (form when body is a URLSearchParams). */
export async function send<T = unknown>(method: string, url: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  const xsrf = xsrfToken();
  if (xsrf) headers['X-XSRF-TOKEN'] = xsrf;
  let payload: BodyInit | undefined;
  if (body instanceof URLSearchParams) {
    headers['Content-Type'] = 'application/x-www-form-urlencoded';
    payload = body.toString();
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  }
  const res = await fetch(url, { method, headers, body: payload, credentials: 'same-origin' });
  const text = await res.text();
  if (!res.ok) {
    let parsed: unknown;
    try { parsed = text ? JSON.parse(text) : undefined; } catch { /* not JSON */ }
    throw new ApiError(res.status, `Request failed (${res.status})`, parsed);
  }
  return (text ? JSON.parse(text) : undefined) as T;
}

export const getAuthConfig = () => getJson<{ orcid: boolean }>('/api/auth/config');
/** The signed-in user, or null when signed out. */
export async function getMe(): Promise<Me | null> {
  try {
    const res = await fetch('/api/me', { headers: { Accept: 'application/json' }, credentials: 'same-origin' });
    if (res.status === 401) return null;
    if (!res.ok) throw new ApiError(res.status, `Request failed (${res.status})`);
    return (await res.json()) as Me;
  } catch (e) {
    if (e instanceof ApiError) throw e;
    throw new ApiError(0, 'Network error');
  }
}
export const requestSignInLink = (email: string) => send('POST', '/api/auth/link', { email });
export const signInWithToken = (token: string) => send<{ userId: number }>('POST', '/login/ott', new URLSearchParams({ token }));
export const signOut = () => send('POST', '/api/auth/logout');
export const patchMe = (p: MePatch) => send<Me>('PATCH', '/api/me', p);
export const requestEmailChange = (email: string) => send('POST', '/api/me/email', { email });
export const verifyEmail = (token: string) => send<{ outcome: EmailOutcome }>('POST', '/api/auth/verify-email', { token });
export const deleteMe = () => send('DELETE', '/api/me');
export type SubscriptionType = Subscription['type'];
export interface SubscriptionInput {
  mainSubjectOnly: boolean;
  newNamesOnly: boolean;
  includeAbstractOnly: boolean;
  includeReferences: boolean;
  filters: SubscriptionFilters;
  sinceYear?: number | null;
  /** On PATCH, `[]` clears it. */
  mentionedIn?: MentionedIn[];
}
export async function getSubscriptions(): Promise<Subscription[]> {
  const res = await fetch('/api/me/subscriptions', { headers: { Accept: 'application/json' }, credentials: 'same-origin' });
  if (!res.ok) throw new ApiError(res.status, `Request failed (${res.status})`);
  return (await res.json()) as Subscription[];
}
export const createSubscription = (type: SubscriptionType, target: string, label: string, o: SubscriptionInput) =>
  send<Subscription>('POST', '/api/me/subscriptions', { type, target, label, ...o, sinceYear: o.sinceYear ?? undefined });
export const patchSubscription = (id: number, p: Partial<SubscriptionInput> & { paused?: boolean }) =>
  send<Subscription>('PATCH', `/api/me/subscriptions/${id}`, p);
export const deleteSubscription = (id: number) => send('DELETE', `/api/me/subscriptions/${id}`);
/** A new private feed URL for the follow; the old one stops working. */
export const newFeedToken = (id: number) => send<Subscription>('POST', `/api/me/subscriptions/${id}/feed-token`);
export async function getHits(params: { subscription?: string; limit: number; offset: number }): Promise<{ limit: number; offset: number; results: Hit[] }> {
  const p = new URLSearchParams({ limit: String(params.limit), offset: String(params.offset) });
  if (params.subscription) p.set('subscription', params.subscription);
  const res = await fetch(`/api/me/hits?${p}`, { headers: { Accept: 'application/json' }, credentials: 'same-origin' });
  if (!res.ok) throw new ApiError(res.status, `Request failed (${res.status})`);
  return (await res.json()) as { limit: number; offset: number; results: Hit[] };
}
export const unsubscribe = (t: string) => send('POST', `/api/unsubscribe?${new URLSearchParams({ t })}`);

/** Downloads the export as a file. */
export async function downloadExport(): Promise<void> {
  const res = await fetch('/api/me/export', { credentials: 'same-origin' });
  if (!res.ok) throw new ApiError(res.status, `Request failed (${res.status})`);
  const url = URL.createObjectURL(await res.blob());
  const a = document.createElement('a');
  a.href = url;
  a.download = 'garrulus-export.json';
  a.click();
  URL.revokeObjectURL(url);
}

export type RegistrationKind = 'ISSN' | 'DOI' | 'URL';
export type RegistrationStatus = 'IDENTIFYING' | 'COVERED' | 'CANDIDATE' | 'DECLINED' | 'CEASED' | 'NOT_IDENTIFIED' | 'WITHDRAWN';
export interface RegistrationJournal {
  id: number;
  title?: string | null;
  issns: string[];
  publisher?: string | null;
  country?: string | null;
  tier: Tier;
  publicationStatus: PublicationStatus;
  routes: string[];
}
export interface Registration {
  id: number;
  kind: RegistrationKind;
  input: string;
  note?: string | null;
  state: 'IDENTIFYING' | 'IDENTIFIED' | 'NOT_IDENTIFIED' | 'WITHDRAWN';
  outcome?: 'NEW_CANDIDATE' | 'EXISTING' | 'CEASED' | null;
  reason?: string | null;
  status: RegistrationStatus;
  journal?: RegistrationJournal | null;
  created: string;
  identifiedAt?: string | null;
}
export const registerJournal = (input: { issn?: string; doi?: string; url?: string; note?: string }) =>
  send<{ id: number }>('POST', '/api/sources/register', input);
async function getSession<T>(url: string): Promise<T> {
  const res = await fetch(url, { headers: { Accept: 'application/json' }, credentials: 'same-origin' });
  if (!res.ok) throw new ApiError(res.status, `Request failed (${res.status})`);
  return (await res.json()) as T;
}
export const getRegistration = (id: number) => getSession<Registration>(`/api/me/registrations/${id}`);
export const listRegistrations = () => getSession<Registration[]>('/api/me/registrations');
export const withdrawRegistration = (id: number) => send('DELETE', `/api/me/registrations/${id}`);

// ---- admin (session + XSRF; the pages are shown only to admins) ----
/** One article of a sample: its title, the distinct names the finder found in title and abstract, and whether it found an act. */
export interface AdminSampleTitle { title: string; names: number; act: boolean }
export interface AdminSample {
  sampledAt: string; route?: string | null; articles: number; withAbstract: number;
  namesPerArticle?: number | null;
  /** The mean number of distinct species-level names per article; absent in samples taken before levels. */
  speciesPerArticle?: number | null;
  actShare?: number | null; taxgroups: Record<string, number>;
  /** The sample's articles, newest first; empty for samples taken before titles were kept. */
  titles?: AdminSampleTitle[];
}
export interface AdminRoute {
  id: number; layer: string; config: Record<string, unknown>; status: string; origin: string;
  verifiedAt?: string | null; lastOk?: string | null; lastError?: string | null;
  onboardedAt?: string | null; backfilledAt?: string | null; created: string;
  /** The site's opt-out that stopped the route (e.g. `search=no`), else absent. */
  optOut?: string | null;
}
export interface AdminSource {
  id: number; openalexId?: string | null; title: string; tier: Tier; active: boolean; worksPerYear?: number | null;
  issnL?: string | null; issns: string[]; origin: string; country?: string | null; publisher?: string | null;
  candidateScore?: number | null; publicationStatus: PublicationStatus; dormant: boolean; revival: boolean;
  /** A proposal, never applied: FOLLOW or EXCLUDE for a measured candidate, UNFOLLOW for a followed journal measured NONE. */
  proposal?: string | null; signalOrigins: string[]; sample?: AdminSample | null; routes: Record<string, number>;
  registrations: number; ceasedReason?: string | null; lastIssueYear?: number | null; continuedBy?: number | null;
  /** The journal's homepage URL (OpenAlex, DOAJ or an admin). */
  homepage?: string | null;
  /** The measured (or pinned) level; null or absent: not measured. */
  level?: AdminLevel | null;
  /** MEASURED, or ADMIN for a pinned level the measurement leaves alone. */
  levelSetBy?: 'MEASURED' | 'ADMIN' | null;
  /** What the level was measured from: INDEX (the indexed works) or SAMPLE (articles read from the journal). */
  levelBasis?: 'INDEX' | 'SAMPLE' | null;
  /** The works (INDEX) or articles (SAMPLE) counted. */
  levelWorks?: number | null;
  /**
   * Species-level names per work or article, names of any rank but OTU per work or article (Broad reads it), and the share
   * of them with an act: the figures the level was measured from.
   */
  speciesPerWork?: number | null; namesPerWork?: number | null; actShare?: number | null;
  levelMeasuredAt?: string | null;
  /** The works Garrulus holds of the journal (list rows and detail). */
  works?: number;
}
export interface AdminSignal { origin: string; firstSeen: string; lastSeen: string; detail: Record<string, unknown> }
export interface AdminRegistration {
  id: number; kind: string; input: string; note?: string | null; state: string; outcome?: string | null;
  reason?: string | null; sourceId?: number | null; sourceTitle?: string | null; sourceTier?: string | null;
  userDisplayName?: string | null; created: string;
}
export interface AdminSourceDetail {
  source: AdminSource; signals: AdminSignal[]; samples: AdminSample[]; routes: AdminRoute[];
  registrations: AdminRegistration[]; disciplines: string[]; disciplineSetBy: string; disciplineSource?: string | null;
  lastIssueYear?: number | null; ceasedReason?: string | null; continuedBy?: SourceRef | null;
  dormantSince?: string | null; dormantEvidence?: Record<string, unknown> | null;
  /** The journal's last feed discovery; missing when it never ran. */
  feedDiscovery?: AdminFeedDiscovery | null;
  /** OpenAlex source ids merged into this journal (sorted); their works are harvested under it. `[]` or absent for none. */
  aliases?: string[];
  /** The collections the journal is a member of, with the origin of the membership (ADMIN, RULE, DOMAIN or ZOBODAT). */
  collections?: AdminCollectionRef[];
  /** The ZOBODAT series mapped to the journal; absent or `[]` for none. */
  zobodatSeries?: AdminZobodatSeries[];
}
/**
 * A ZOBODAT series: `url` is its page on zobodat.at, `years` the distinct years of the volumes read (newest first),
 * `outcome` how the journal was found (ISSN, SERIES, TITLE, NEW), `sourceId` null once detached.
 */
export interface AdminZobodatSeries {
  seriesId: number; title: string; url: string; sourceId: number | null; volumes: number; years: number[];
  newestYear?: number | null; oldestYear?: number | null; outcome?: string | null; ceaseProposed: boolean;
  readAt?: string | null; error?: string | null;
  /** An admin moved or detached it: the weekly job never maps it again until it is reset. */
  adminSet?: boolean;
}
export interface AdminCollectionRef { slug: string; title: string; kind: 'CURATED' | 'DOMAIN'; origin?: string | null }
export type FeedDiscoveryOutcome = 'ROUTE_ADDED' | 'NO_FEED' | 'NONE_BELONGS' | 'UNCONFIRMED' | 'REFUSED' | 'NO_HOMEPAGE';
/** What `DISCOVER_FEEDS` found for a journal: the candidates as a site lookup reports them. */
export interface AdminFeedDiscovery { runAt: string; outcome: FeedDiscoveryOutcome; candidates: LookupFeed[] }
export interface AdminSourceFilter {
  tier?: string; origin?: string; country?: string; publicationStatus?: string; dormant?: boolean;
  /** true: any proposal; false: none; or one value (FOLLOW, EXCLUDE, UNFOLLOW, CEASE). */
  registered?: boolean; proposal?: boolean | string; revival?: boolean; q?: string; sort?: string; limit?: number; offset?: number;
  /** A route layer: only journals without a PENDING, VERIFIED or ACTIVE route of it (BROKEN and PAUSED count as missing). */
  missingRoute?: string;
  /** Only journals with (true) or without (false) a homepage. */
  homepage?: boolean;
  /** One level (TAXONOMIC, SPECIES, BROAD, NONE) or UNMEASURED. */
  level?: string;
  /** Only journals with at least this candidate score, 0 to 1; those without a score are left out. */
  minScore?: number;
  /** A collection slug: only its member journals, public or not. */
  collection?: string;
}
export interface AdminPatch {
  /** The admin's title, which the monthly seeding then keeps. */
  title?: string;
  tier?: Tier; active?: boolean; publicationStatus?: PublicationStatus; ceasedReason?: string;
  lastIssueYear?: number; continuedBy?: number; dismissDormant?: boolean; disciplines?: string[]; releaseDisciplines?: boolean;
  /** The admin's homepage, a public http(s) URL (the seeding then keeps it); null or '' empties it. */
  homepage?: string | null;
  /** ISSNs to add (400 for an invalid one, 409 `{sourceId,title}` when another journal holds one; the journal is identified again). */
  addIssns?: string[];
  removeIssns?: string[];
  /** Pins the level (the measurement then leaves it alone). */
  level?: AdminLevel;
  /** Gives a pinned level back to the measurement (the level stays until the next one). */
  releaseLevel?: boolean;
}
export interface LayerHealthDay { layer: string; day: string; state: 'OK' | 'DEGRADED' | 'FAILING'; failedRuns: number; yield: number }
export interface CoverageRow { sourceId: number; title: string; country?: string | null; layer: string; sightings28d: number; misses: number }
export interface LayersView {
  health: LayerHealthDay[];
  contribution: Record<string, Record<string, number>>;
  contributionByCountry: Record<string, Record<string, Record<string, number>>>;
  /** Language code (ISO 639-1) or `UNDECIDED`, then layer. */
  contributionByLanguage?: Record<string, Record<string, Record<string, number>>>;
  coverage: CoverageRow[];
}
/** A licence value the indexer could not map to a code (licence_unmapped); `ignoredAt` once an admin marked it as no licence. */
export interface UnmappedLicence {
  origin: string; value: string; seen: number; firstSeen: string; lastSeen: string; example?: string | null; ignoredAt?: string | null;
}
/** How far the feed layer is ahead of Crossref and OpenAlex over the 28 days up to `day` (feed_lead); hours are null without such works. */
export interface FeedLead { day: string; works: number; medianHours?: number | null; p90Hours?: number | null; onlyFeed: number }
export interface AdminStatus {
  /** When the counts (tasks, works, task flow, PDFs) were taken (ISO instant); they are null until the server's first count is done. */
  asOf?: string | null;
  /** New counts are being taken in the background: ask again for them. */
  counting?: boolean;
  tasks: Record<string, Record<string, number>> | null;
  works: Record<string, Record<string, number>> | null;
  sources: Record<string, number>;
  apiUsage: Record<string, unknown>[];
  harvestRuns: Record<string, unknown>[];
  xrReleases: Record<string, unknown>[];
  backfillRuns: Record<string, unknown>[];
  finderRollouts: Record<string, unknown>[];
  /** Per task type: QUEUED due now by priority and waiting for later, DONE in the last hour and day, run times. */
  taskFlow?: Record<string, TaskFlow> | null;
  /** The newest feed lead row of the coverage check, null before the first one. */
  feedLead?: FeedLead | null;
  /** The PDF route's store and what it asked of hosts (admin status). */
  pdf?: PdfStatus | null;
}
/**
 * Per tree files (distinct by sha256) and bytes; bytes fetched in 30 days (a shared file once); today's PDF,
 * PDF_BACKFILL and PDF_LANDING calls; hosts with most candidates over 30 days (ok and down are part of
 * tried; forbidden: robots.txt, search=no or a TDM reservation; skipped: after refusals in a row, or excluded).
 */
export interface PdfStatus {
  stores: { store: 'OPEN' | 'CLOSED'; files: number; bytes: number }[];
  bytesLast30Days: number;
  usageToday: Record<string, number>;
  hosts: { host: string; tried: number; ok: number; down: number; forbidden: number; skipped: number }[];
}
/** How a task type flows; run times in seconds over the last hour, `oldestDue` the earliest run_after of a due task. */
export interface TaskFlow {
  due: Record<string, number>; waiting: number; doneLastHour: number; doneLastDay: number;
  medianSeconds?: number | null; p90Seconds?: number | null; oldestDue?: string | null;
}
/** One host (limiter key) or step (content route, top-up) of the indexer's outbound summaries; times in ms. */
export interface HttpStatRow {
  kind: 'HOST' | 'STEP'; key: string; calls: number; hits: number; waitMs: number; maxWaitMs: number; timeMs: number;
  retries: number; ok: number; clientErrors: number; serverErrors: number; ioErrors: number;
  /** requests refused at once because the service was held down or the site paused (not in `calls`) */
  failFast: number;
}
export interface HttpSummary {
  hours: number; periods: number; start?: string | null; end?: string | null; hosts: HttpStatRow[]; steps: HttpStatRow[];
}

export async function getAdmin<T>(url: string, signal?: AbortSignal): Promise<T> {
  let res: Response;
  try {
    res = await fetch(url, { headers: { Accept: 'application/json' }, credentials: 'same-origin', signal });
  } catch {
    throw new ApiError(0, 'Network error');
  }
  if (!res.ok) {
    let body: unknown;
    try { body = await res.json(); } catch { /* no JSON body */ }
    throw new ApiError(res.status, `Request failed (${res.status})`, body);
  }
  return (await res.json()) as T;
}
export function listAdminSources(f: AdminSourceFilter): Promise<{ total: number; items: AdminSource[] }> {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(f)) if (v !== undefined && v !== '') p.set(k, String(v));
  return getAdmin(`/api/admin/sources?${p}`);
}
/**
 * One follow state's newest samples with a species count: species per article percentiles, how many reach the taxonomic
 * act share (`withActs`) and the journals of the state by level (`UNMEASURED`: none).
 */
export interface SampleTierStats {
  tier: string; journals: number; sampled: number; p10?: number | null; p25?: number | null; p50?: number | null;
  p75?: number | null; p90?: number | null; withActs: number;
  levels: Partial<Record<AdminLevel | 'UNMEASURED', number>>;
}
export interface SampleStats {
  tiers: SampleTierStats[];
  /** Active candidate and followed journals by proposal (FOLLOW, EXCLUDE, UNFOLLOW). */
  proposals: Record<string, number>;
}
/** The calibration of the levels: followed journals' samples and levels next to the candidates'. */
export const getAdminSampleStats = () => getAdmin<SampleStats>('/api/admin/sources/sample-stats');
export const getAdminSource = (id: number | string) => getAdmin<AdminSourceDetail>(`/api/admin/sources/${encodeURIComponent(id)}`);
/** One journal of a group of possible duplicates (same title key); `works` counts its works. */
export interface DuplicateSource {
  id: number; title: string; tier: string; publicationStatus: string; issns: string[];
  openalexId?: string | null; homepage?: string | null; works: number;
}
export interface DuplicateGroup { titleKey: string; sources: DuplicateSource[] }
/** The journals that share a title key, groups of two or more; groups marked "not duplicates" are left out, or with `dismissed` the only ones listed. */
export const listAdminDuplicates = (dismissed = false) =>
  getAdmin<DuplicateGroup[]>(`/api/admin/sources/duplicates${dismissed ? '?dismissed=true' : ''}`);
/** Marks the journals (2 to 20 ids) as not duplicates of each other: their group leaves the list (204). */
export const dismissAdminDuplicates = (ids: number[]) => send<void>('POST', '/api/admin/sources/duplicates/dismiss', { ids });
/** Takes the mark back (204). */
export const undismissAdminDuplicates = (ids: number[]) => send<void>('POST', '/api/admin/sources/duplicates/undismiss', { ids });
/** The journals Garrulus already has under that title (a group, also of one journal), `[]` for none; 400 when the text has no letter. */
export const findAdminDuplicates = (title: string) =>
  getAdmin<DuplicateGroup[]>(`/api/admin/sources/duplicates?title=${encodeURIComponent(title)}`);
/**
 * Queues the merge of journal `id` into `into` (202 `{id}` of the task). 400 for the same journal; 404 for an unknown
 * one, or `{mergedInto}` for one that was merged already; 409 `{error, into, taskId}` when a merge of `id` (or of
 * `into`) is queued already. Journals with different OpenAlex ids merge too: the removed id becomes an alias.
 */
export const mergeAdminSource = (id: number, into: number) => send<{ id: number }>('POST', `/api/admin/sources/${id}/merge`, { into });
export const patchAdminSource = (id: number, p: AdminPatch) => send<AdminSource>('PATCH', `/api/admin/sources/${id}`, p);
/** What "Apply to all" did; `failed` names the journals the server could not change and why. */
export interface BulkTierResult { changed: number; unchanged: number; failed: { id: number; title: string; error: string }[] }
/**
 * Sets `tier` on every journal of the admin list's filter (without paging and sort), each as a PATCH does it. `expected`
 * is the total shown: a filter that now holds another number answers 409 `{total}` and changes nothing. At most 5000.
 */
export function bulkTierAdminSources(f: AdminSourceFilter, tier: Tier, expected: number): Promise<BulkTierResult> {
  const filter: Record<string, string> = {};
  for (const [k, v] of Object.entries(f)) {
    if (v !== undefined && v !== '' && k !== 'limit' && k !== 'offset' && k !== 'sort') filter[k] = String(v);
  }
  return send<BulkTierResult>('POST', '/api/admin/sources/bulk-tier', { filter, tier, expected });
}
export type BulkCollectionAction = 'ADD' | 'REMOVE';
/**
 * Adds journals to a curated collection or removes them: the ticked `ids`, or every journal of the admin list's filter
 * (`expected` is the total shown; a filter that holds another number answers 409 `{total}` and changes nothing).
 */
export function bulkCollectionAdminSources(
  target: { collection: string; action: BulkCollectionAction } & ({ ids: number[] } | { filter: AdminSourceFilter; expected: number }),
): Promise<BulkTierResult> {
  const { collection, action } = target;
  if ('ids' in target) return send<BulkTierResult>('POST', '/api/admin/sources/bulk-collection', { collection, action, ids: target.ids });
  const filter: Record<string, string> = {};
  for (const [k, v] of Object.entries(target.filter)) {
    if (v !== undefined && v !== '' && k !== 'limit' && k !== 'offset' && k !== 'sort') filter[k] = String(v);
  }
  return send<BulkTierResult>('POST', '/api/admin/sources/bulk-collection', { collection, action, filter, expected: target.expected });
}
export const sampleAdminSource = (id: number) => send<{ id: number }>('POST', `/api/admin/sources/${id}/sample`);
/** Queues feed discovery for the journal now (202), whatever the automatic switch says. */
export const discoverAdminFeeds = (id: number) => send<{ id: number }>('POST', `/api/admin/sources/${id}/discover-feeds`);
export const addAdminRoute = (id: number, layer: string, config: unknown) =>
  send<{ id: number }>('POST', `/api/admin/sources/${id}/routes`, { layer, config });
export const setAdminRouteStatus = (id: number, routeId: number, status: 'PAUSED' | 'ACTIVE') =>
  send<AdminRoute>('PATCH', `/api/admin/sources/${id}/routes/${routeId}`, { status });
/** Queues the route's check (VERIFY_ROUTE) again. */
export const verifyAdminRoute = (id: number, routeId: number) =>
  send<{ id: number }>('POST', `/api/admin/sources/${id}/routes/${routeId}/verify`);
/** Pause or activate any route by its id, also a publisher feed, which has no journal. */
export const setAdminRouteStatusById = (routeId: number, status: 'PAUSED' | 'ACTIVE') =>
  send<AdminRoute>('PATCH', `/api/admin/routes/${routeId}`, { status });
/** Deletes the journal's route for good (204). */
export const deleteAdminRoute = (id: number, routeId: number) =>
  send<void>('DELETE', `/api/admin/sources/${id}/routes/${routeId}`);
/** Deletes any route by its id, also a publisher feed (204). */
export const deleteAdminRouteById = (routeId: number) => send<void>('DELETE', `/api/admin/routes/${routeId}`);
/** Queues the check of any route by its id again. */
export const verifyAdminRouteById = (routeId: number) => send<{ id: number }>('POST', `/api/admin/routes/${routeId}/verify`);
/**
 * Adds a publisher feed: one feed of several journals, a route of no journal (scope `multi`; the indexer places each
 * item on its journal). 202 `{id}`; 409 `{routeId, sourceId, sourceTitle}` names the route that reads the URL already
 * (`sourceId` null for a publisher feed).
 */
export const addAdminPublisherFeed = (url: string) =>
  send<{ id: number }>('POST', '/api/admin/routes', { layer: 'FEED', config: { url, scope: 'multi' } });
/** The route that holds a URL, as the 409 of a publisher feed names it. */
export interface RouteHolder { routeId?: number; sourceId?: number | null; sourceTitle?: string | null }
/** A route of the list of all routes, with its journal; a publisher feed has none (the journal fields are null). */
export interface AdminRouteListItem extends AdminRoute {
  sourceId?: number | null; sourceTitle?: string | null; sourceTier?: Tier | null; sourceActive?: boolean | null;
  sourcePublicationStatus?: PublicationStatus | null;
}
export interface AdminRouteFilter { layer?: string; status?: string; q?: string; limit?: number; offset?: number }
export function listAdminRoutes(f: AdminRouteFilter): Promise<{ total: number; items: AdminRouteListItem[] }> {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(f)) if (v !== undefined && v !== '') p.set(k, String(v));
  return getAdmin(`/api/admin/routes?${p}`);
}
/**
 * A journal OpenAlex knows (its id), or one it does not (ISSN and title), or one with neither (title, homepage and
 * optionally a harvest route). 202 queues ADD_SOURCE; 409 names the journal that holds the ISSN, or has the title and homepage host.
 */
export type AddAdminSource = { openalexId: string; tier: string } | { issn: string; title: string; tier: string }
  | { title: string; homepage: string; tier: string; route: { layer: string; config: Record<string, unknown> } | null };
/** A journal that has the title of one being added. */
export interface SimilarJournal { id: number; title: string; tier: string }
/** 202 `{id}` of the task; for a journal added by ISSN, `similar` lists the journals that already have its title. */
export const addAdminSource = (r: AddAdminSource) => send<{ id: number; similar?: SimilarJournal[] }>('POST', '/api/admin/sources', r);
export const getAdminLayers = () => getAdmin<LayersView>('/api/admin/layers');
/** Answers at once with the last counts (`asOf`) and takes new ones in the background; `fresh` waits for them, for minutes. */
export const getAdminStatus = (fresh = false, signal?: AbortSignal) =>
  getAdmin<AdminStatus>(fresh ? '/api/admin/status?fresh=true' : '/api/admin/status', signal);
/** One service the indexer tracks (the register): Instants are ISO strings. */
export interface ServiceStatus {
  id: string; name: string; url: string;
  state: 'UP' | 'DOWN' | 'UNKNOWN';
  since: string | null; lastOkAt: string | null; lastFailureAt: string | null; lastError: string | null;
  /** When a down service may be asked again. */
  nextTry: string | null;
  holdSeconds: number;
  /** Set while a "Test now" waits for the indexer; the indexer clears it and sets `testedAt`. */
  testRequestedAt: string | null; testedAt: string | null; testResult: string | null;
  /** False for a row whose service is no longer configured. */
  inRegister: boolean;
}
/** The tracked services, down ones first, then by name. */
export const getAdminServices = () => getAdmin<ServiceStatus[]>('/api/admin/services');
/** Asks the indexer to test a service now (202; 404 when unknown or not in the register). */
export const testAdminService = (id: string) => send<{ id: string }>('POST', `/api/admin/services/${encodeURIComponent(id)}/test`);
/** An outbox position: the writing transaction's id and the row's sequence number. */
export interface SearchCursor { xid: number; seq: number }
/** The live Elasticsearch index; `docs` (works) and the sizes are null when Elasticsearch could not be read. */
export interface SearchLive {
  name: string; docs: number | null; primaryBytes: number | null; totalBytes: number | null;
  created: string; cursor: SearchCursor; swappedAt: string | null; syncedAt: string | null; lastError: string | null;
}
/** The index being built: `builtUntilId` of `maxListedId` is its progress through the work ids. */
export interface SearchBuilding { name: string; builtUntilId: number; maxListedId: number; docs: number; created: string }
export interface SearchFailure { workId: number; index: string; error: string; at: string }
export interface SearchNode { node: string; totalBytes: number; usedBytes: number; availBytes: number }
/** The search index for the admin Index tab; the Postgres parts always come, `nodes` and the live sizes only with `esError` null. */
export interface AdminSearch {
  alias: string; version: number; live: SearchLive | null; building: SearchBuilding | null;
  /** Rows after the live index's cursor and the age of the oldest in seconds. */
  outbox: { rows: number; oldestSeconds: number };
  failures: SearchFailure[]; nodes: SearchNode[] | null; esError: string | null;
}
export const getAdminSearch = () => getAdmin<AdminSearch>('/api/admin/search');
/** Queues a search index rebuild (202 `{id}`; one already queued answers its id). */
export const rebuildSearch = () => send<{ id: number }>('POST', '/api/admin/search/rebuild');
/** The indexer's outbound HTTP summed over the last `hours` (1 to 168). */
export const getAdminHttp = (hours = 24) => getAdmin<HttpSummary>(`/api/admin/http?hours=${hours}`);
/** The unmapped licence values seen most often. */
export const listUnmappedLicences = () => getAdmin<UnmappedLicence[]>('/api/admin/licences?limit=50');
/** The unmapped licence values an admin ignored, most seen first. */
export const listIgnoredLicences = () => getAdmin<UnmappedLicence[]>('/api/admin/licences?ignored=true&limit=2000');
/** Marks an unmapped licence value as no licence to map (ignored) or lists it again. */
export const setLicenceIgnored = (origin: string, value: string, ignored: boolean) =>
  send<UnmappedLicence>('PATCH', '/api/admin/licences', { origin, value, ignored });

/** The codes a licence page can be mapped to (the indexer's licence codes). */
export const LICENCE_CODES = [
  'cc-by', 'cc-by-sa', 'cc-by-nd', 'cc-by-nc', 'cc-by-nc-sa', 'cc-by-nc-nd', 'cc0', 'public-domain', 'ogl', 'boai',
] as const;
/** A journal policy page mapped to a licence code (licence_page); SUSPENDED maps to nothing until confirmed. */
export interface LicencePage {
  pageKey: string; code: string; state: 'ACTIVE' | 'SUSPENDED'; readUrl: string; selector?: string | null;
  policyText: string; policyHash?: string | null; note?: string | null; confirmedBy?: string | null;
  confirmedAt?: string | null; created: string; lastCheckAt?: string | null;
  lastCheckOutcome?: 'SAME' | 'CHANGED' | 'NO_POLICY' | 'UNREACHABLE' | 'BASELINE' | null;
  lastCheckText?: string | null; lastCheckHash?: string | null; unreachableSince?: string | null; suspendedAt?: string | null;
}
/** A change of a licence page: by an admin (ORCID iD or `token`) or the monthly `check`. */
export interface LicencePageEvent {
  id: number; pageKey: string; at: string; actor: string;
  action: 'CREATED' | 'CONFIRMED' | 'RECODED' | 'REMOVED' | 'SUSPENDED' | 'BASELINE';
  oldCode?: string | null; newCode?: string | null; policyHash?: string | null; note?: string | null;
}
/** A read of a licence page by the indexer: DONE with the policy text it found, or FAILED with the reason. */
export interface LicencePageRead {
  id: number; url: string; selector?: string | null; state: 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED';
  reason?: string | null; finalUrl?: string | null; policyText?: string | null; policyHash?: string | null;
  requestedBy?: string | null; created: string; finished?: string | null;
}
export const listLicencePages = () => getAdmin<LicencePage[]>('/api/admin/licence-pages');
export const licencePageEvents = (page: string) =>
  getAdmin<LicencePageEvent[]>(`/api/admin/licence-pages/events?page=${encodeURIComponent(page)}`);
/** Asks the indexer to read a page (202 `{id}`); poll `getLicencePageRead`. */
export const readLicencePage = (url: string, selector?: string | null) =>
  send<{ id: number }>('POST', '/api/admin/licence-pages/reads', { url, selector: selector || null });
export const getLicencePageRead = (id: number) => getAdmin<LicencePageRead>(`/api/admin/licence-pages/reads/${id}`);
/** Maps a page to a code or recodes it, with a finished read's text as its confirmed policy. */
export const saveLicencePage = (v: { page?: string | null; code: string; readId: number; note?: string | null }) =>
  send<LicencePage>('PUT', '/api/admin/licence-pages', v);
/** Confirms a page after a check: the last check's text becomes its policy and the page is active again. */
export const confirmLicencePage = (page: string) => send<LicencePage>('POST', '/api/admin/licence-pages/confirm', { page });
export const removeLicencePage = (page: string) =>
  send<void>('DELETE', `/api/admin/licence-pages?page=${encodeURIComponent(page)}`);

export type TaskState = 'QUEUED' | 'RUNNING' | 'DONE' | 'DEAD';
export interface AdminTask {
  id: number; type: string; payload: unknown; priority: string; state: TaskState; attempts: number; runAfter: string;
  lastError?: string | null; dedupKey?: string | null; created: string; started?: string | null; finished?: string | null;
}
/** A kind of error: the last error with every run of digits written `#`, and how many tasks ended with it. */
export interface TaskErrorGroup { error: string; n: number }
/** `due`: only QUEUED tasks that may run now (no effect on another state). */
export interface AdminTaskFilter {
  type?: string; state?: TaskState; priority?: string; due?: boolean; error?: string; limit?: number; offset?: number;
}
/** `total` is counted up to 10,000; `totalCapped` says that there are more. */
export interface AdminTaskPage { total: number; totalCapped?: boolean; errors: TaskErrorGroup[]; items: AdminTask[] }
export function listAdminTasks(f: AdminTaskFilter): Promise<AdminTaskPage> {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(f)) if (v !== undefined && v !== '') p.set(k, String(v));
  return getAdmin(`/api/admin/tasks?${p}`);
}
/** Queues a DEAD task again; 409 when it is no longer dead or the same task already waits. */
export const requeueAdminTask = (id: number) => send<AdminTask>('POST', `/api/admin/tasks/${id}/requeue`);

export type LookupState = 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED';
export type FeedBelongs = 'YES' | 'NO' | 'NO_EVIDENCE';
/** The page a lookup read. */
export interface LookupPage { finalUrl: string; title?: string | null; issns: string[]; kind: string }
/** A known journal the site belongs to; `reasons` are the matcher's codes (`issn`, `homepage-host`, `feed-dois`, ...). */
export interface LookupMatch {
  sourceId: number; title: string; tier?: Tier | null; publicationStatus?: PublicationStatus | null; reasons: string[];
  doiHits: number; hasFeedRoute: boolean; routeUrls: string[];
}
/** A candidate feed; `belongs` is keyed by the matched journal's id (as a string). */
export interface LookupFeed {
  url: string; origin: string; format?: string | null; items: number; doiShare: number; abstractShare: number;
  newest?: string | null; belongs: Record<string, FeedBelongs>; multiJournal: boolean; problem?: string | null; recommended: boolean;
}
export interface LookupRouteHint { layer: string; config: Record<string, unknown> }
/** The report of a lookup; fields the indexer left null are missing. */
export interface LookupResult {
  page?: LookupPage | null; matches?: LookupMatch[]; feeds?: LookupFeed[]; otherRoutes?: LookupRouteHint[];
  notChecked?: string[]; failed?: string | null;
}
export interface Lookup {
  id: number; url: string; state: LookupState; reason?: string | null; created: string; finished?: string | null;
  result?: LookupResult | null;
}
export interface LookupListItem {
  id: number; url: string; state: LookupState; reason?: string | null; created: string; finished?: string | null;
  bestMatch?: string | null;
}
/** Starts a site lookup (202); the same address looked up within the hour answers that lookup's id unless `force`. */
export const createLookup = (url: string, force = false) => send<{ id: number }>('POST', '/api/admin/lookups', { url, force });
export const getLookup = (id: number | string) => getAdmin<Lookup>(`/api/admin/lookups/${encodeURIComponent(id)}`);
export const listLookups = (limit = 20) => getAdmin<LookupListItem[]>(`/api/admin/lookups?limit=${limit}`);

/** A collection in the admin list: `journals` are its public members; `titleSetByAdmin` keeps a DOMAIN collection's title through the rebuild. */
export interface AdminCollection {
  slug: string; kind: 'CURATED' | 'DOMAIN'; domain?: string | null; title: string; description?: string | null;
  homepage?: string | null; titleSetByAdmin: boolean; journals: number;
}
/** One collection with all its members (`journalIds`, public or not), the rule domains and the journals a rule may not add. */
export interface AdminCollectionDetail extends AdminCollection { journalIds: number[]; rules: string[]; exclusions: number[] }
export const listAdminCollections = (kind?: 'CURATED' | 'DOMAIN') =>
  getAdmin<AdminCollection[]>(kind ? `/api/admin/collections?${new URLSearchParams({ kind })}` : '/api/admin/collections');
export const getAdminCollection = (slug: string) => getAdmin<AdminCollectionDetail>(`/api/admin/collections/${encodeURIComponent(slug)}`);
/** A new curated collection (201; 400 for a bad slug, 409 for a taken one). The slug is final. */
export const createAdminCollection = (c: { slug: string; title: string; description?: string | null; homepage?: string | null }) =>
  send<AdminCollectionDetail>('POST', '/api/admin/collections', c);
/** Changes title, description and homepage (a DOMAIN collection: title and description only). */
export const patchAdminCollection = (slug: string, p: { title?: string; description?: string | null; homepage?: string | null }) =>
  send<AdminCollectionDetail>('PATCH', `/api/admin/collections/${encodeURIComponent(slug)}`, p);
export const deleteAdminCollection = (slug: string) => send<void>('DELETE', `/api/admin/collections/${encodeURIComponent(slug)}`);
/** Replaces the rule domains of a curated collection; the server queues a rebuild. */
export const setAdminCollectionRules = (slug: string, domains: string[]) =>
  send<{ rules: string[] }>('PUT', `/api/admin/collections/${encodeURIComponent(slug)}/rules`, domains);
export const addAdminCollectionMember = (slug: string, sourceId: number) =>
  send<void>('POST', `/api/admin/collections/${encodeURIComponent(slug)}/members/${sourceId}`);
/**
 * Moves a ZOBODAT series, with its route and collection membership, to another journal, or detaches it from this one (its
 * route is paused); both stay as decided until `RESET` gives the series back to the weekly job's rules.
 */
export const changeAdminZobodatSeries = (sourceId: number, change: { seriesId: number; action: 'MOVE'; targetId: number } | { seriesId: number; action: 'DETACH' | 'RESET' }) =>
  send<AdminZobodatSeries>('PUT', `/api/admin/sources/${sourceId}/zobodat-series`, change);
/** Removes a member; one a rule or the ZOBODAT job added is also excluded, so it is not added again. */
export const removeAdminCollectionMember = (slug: string, sourceId: number) =>
  send<void>('DELETE', `/api/admin/collections/${encodeURIComponent(slug)}/members/${sourceId}`);
/** Queues the rebuild of the DOMAIN collections and the members of the rules (202 `{id}`). */
export const rebuildAdminCollections = () => send<{ id: number }>('POST', '/api/admin/collections/rebuild');
