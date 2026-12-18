import { useState, type ReactNode } from 'react';
import { Alert, Button, Textarea, TextInput } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router-dom';
import {
  addAdminCollectionMember, deleteAdminCollection, getAdminCollection, getAdminSource, listAdminCollections, listAdminSources,
  rebuildAdminCollections, removeAdminCollectionMember, setAdminCollectionRules, type AdminCollection, type AdminCollectionDetail,
  type AdminSource,
} from '../../api';
import { ConfirmButton } from '../../components/ConfirmButton';
import styles from '../../ui/pages.module.css';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { CollectionDialog } from './CollectionDialog';
import { QueryState, SafeUrl, errMessage } from './adminUi';

/** The most members the page lists (the server's page limit). */
const MEMBER_LIMIT = 500;
const kindLabel = (c: Pick<AdminCollection, 'kind'>) => (c.kind === 'DOMAIN' ? 'Website' : 'Curated');

/** Journals to add: a numeric id looks the journal up, anything else searches the titles, ISSNs and addresses. */
function AddMember({ c, members }: { c: AdminCollection; members: Set<number> }) {
  const client = useQueryClient();
  const [text, setText] = useState('');
  const [problem, setProblem] = useState<string | null>(null);
  const t = text.trim();
  const byId = /^\d+$/.test(t);
  const found = useQuery({ queryKey: ['admin', 'collection-add', t], enabled: t.length >= 3 && !byId,
    queryFn: () => listAdminSources({ q: t, limit: 8 }) });
  const withId = useQuery({ queryKey: ['admin', 'source', t], enabled: byId, retry: false, queryFn: () => getAdminSource(t) });
  const options: AdminSource[] = (byId ? (withId.data ? [withId.data.source] : []) : found.data?.items ?? []).filter((x) => !members.has(x.id));
  const add = useMutation({
    mutationFn: (id: number) => addAdminCollectionMember(c.slug, id),
    onSuccess: () => {
      setProblem(null);
      client.invalidateQueries({ queryKey: ['admin', 'collection', c.slug] });
      client.invalidateQueries({ queryKey: ['admin', 'sources'] });
      client.invalidateQueries({ queryKey: ['admin', 'collections'] });
    },
    onError: (e) => setProblem(errMessage(e)),
  });
  return (
    <div>
      <TextInput label="Add a journal (id or title)" value={text} onChange={(e) => setText(e.target.value)} w={420} />
      {options.length > 0 && (
        <ul>{options.map((o) => (
          <li key={o.id} className={classes.actions}>
            <span>{o.title} <span className={classes.muted}>(id {o.id})</span></span>
            <Button size="xs" loading={add.isPending && add.variables === o.id} onClick={() => add.mutate(o.id)}>Add {o.title}</Button>
          </li>
        ))}</ul>
      )}
      {byId && withId.isError && <p className={classes.muted}>No journal with id {t}.</p>}
      {t.length >= 3 && !byId && found.data && options.length === 0 && <p className={classes.muted}>No journal found.</p>}
      {problem && <Alert color="red">{problem}</Alert>}
    </div>
  );
}

/** The rule domains of a curated collection: one per line; saving queues the rebuild that adds the journals of those websites. */
function Rules({ d }: { d: AdminCollectionDetail }) {
  const client = useQueryClient();
  const [text, setText] = useState(d.rules.join('\n'));
  const [note, setNote] = useState<ReactNode>(null);
  const save = useMutation({
    mutationFn: () => setAdminCollectionRules(d.slug, text.split(/\s+/).filter(Boolean)),
    onSuccess: (r) => {
      setText(r.rules.join('\n'));
      setNote(<Alert>Rules saved. A rebuild is queued: the journals of these websites join the collection within minutes.</Alert>);
      client.invalidateQueries({ queryKey: ['admin', 'collection', d.slug] });
    },
    onError: (e) => setNote(<Alert color="red">{errMessage(e)}</Alert>),
  });
  return (
    <div>
      <Textarea label="Website domains, one per line" description="Every journal of these websites becomes a member (springer.com, nature.com)."
        value={text} onChange={(e) => setText(e.target.value)} autosize minRows={2} w={420} />
      <div className={classes.actions}>
        <Button loading={save.isPending} onClick={() => { setNote(null); save.mutate(); }}>Save rules</Button>
      </div>
      {note}
    </div>
  );
}

/** One collection's members (all journals, public or not), with add and remove for a curated one, and its rules. */
function Members({ slug }: { slug: string }) {
  const client = useQueryClient();
  const detail = useQuery({ queryKey: ['admin', 'collection', slug], queryFn: () => getAdminCollection(slug) });
  const list = useQuery({ queryKey: ['admin', 'sources', 'collection', slug, detail.data?.journalIds.length], enabled: detail.isSuccess,
    queryFn: () => listAdminSources({ collection: slug, sort: 'title', limit: MEMBER_LIMIT }) });
  const [problem, setProblem] = useState<string | null>(null);
  const remove = useMutation({
    mutationFn: (id: number) => removeAdminCollectionMember(slug, id),
    onSuccess: () => {
      setProblem(null);
      client.invalidateQueries({ queryKey: ['admin', 'collection', slug] });
      client.invalidateQueries({ queryKey: ['admin', 'sources'] });
      client.invalidateQueries({ queryKey: ['admin', 'collections'] });
    },
    onError: (e) => setProblem(errMessage(e)),
  });
  const d = detail.data;
  const curated = d?.kind === 'CURATED';
  return (
    <section className={classes.section} aria-label={d ? `Members of ${d.title}` : 'Members'}>
      <QueryState query={detail}>
        {d && (
          <>
            <h2>{d.title}</h2>
            {d.description && <p>{d.description}</p>}
            {d.homepage && <p><SafeUrl value={d.homepage} asLink /></p>}
            {curated ? <Rules key={d.rules.join()} d={d} />
              : <p className={classes.muted}>The journals of a website collection follow the websites of the journals: the nightly rebuild sets them, so they are not edited by hand{d.domain ? ` (all journals on ${d.domain})` : ''}.</p>}
            {d.exclusions.length > 0 && (
              <p className={classes.muted}>
                Excluded: {d.exclusions.map((id, i) => <span key={id}>{i > 0 && ', '}<Link to={`/admin/journals/${id}`}>{`journal ${id}`}</Link></span>)}.
                A rule or the ZOBODAT job does not add them again; adding one by hand lifts its exclusion.
              </p>
            )}
            <h3>{d.journalIds.length} {d.journalIds.length === 1 ? 'member' : 'members'} ({d.journals} public)</h3>
            {curated && <AddMember c={d} members={new Set(d.journalIds)} />}
            {problem && <Alert color="red">{problem}</Alert>}
            <QueryState query={list}>
              {list.data && (
                <>
                  {list.data.total > MEMBER_LIMIT && <p className={classes.muted}>The first {MEMBER_LIMIT} of {list.data.total}, by title.</p>}
                  <ul>{list.data.items.map((s) => (
                    <li key={s.id} className={classes.actions}>
                      <Link to={`/admin/journals/${s.id}`}>{s.title}</Link>
                      <span className={classes.muted}>{s.tier === 'FOLLOWED' && s.active ? 'public' : 'not public'}</span>
                      {curated && (
                        <ConfirmButton size="xs" variant="subtle" color="red" loading={remove.isPending && remove.variables === s.id}
                          confirmLabel="Yes, remove" onConfirm={() => remove.mutate(s.id)}
                          question={<>Remove {s.title} from {d.title}? A member that a rule or the ZOBODAT job added is excluded. It will not be re-added automatically.</>}>
                          Remove {s.title}
                        </ConfirmButton>
                      )}
                    </li>
                  ))}</ul>
                </>
              )}
            </QueryState>
          </>
        )}
      </QueryState>
    </section>
  );
}

/**
 * Why a collection cannot be deleted (the API answers 409), or null: a website collection and the ZOBODAT collection would
 * only be made again by their jobs, without the admin's exclusions.
 */
export function notDeletable(c: Pick<AdminCollection, 'kind' | 'slug'>): string | null {
  if (c.kind === 'DOMAIN') return 'A website collection cannot be deleted: the nightly rebuild creates it again from the journals\' websites.';
  if (c.slug === 'zobodat') return 'The ZOBODAT collection cannot be deleted: the ZOBODAT job fills it. Remove journals instead.';
  return null;
}

function Row({ c, open, onOpen, onEdit }: { c: AdminCollection; open: boolean; onOpen: () => void; onEdit: () => void }) {
  const client = useQueryClient();
  const kept = notDeletable(c);
  const [problem, setProblem] = useState<string | null>(null);
  const del = useMutation({
    mutationFn: () => deleteAdminCollection(c.slug),
    onSuccess: () => { client.invalidateQueries({ queryKey: ['admin', 'collections'] }); },
    onError: (e) => setProblem(errMessage(e)),
  });
  return (
    <tr data-testid="collection-row">
      <td>{c.title}{c.homepage && <> <SafeUrl value={c.homepage} asLink /></>}</td>
      <td>{c.slug}</td>
      <td>{kindLabel(c)}</td>
      <td className={classes.num}>{c.journals}</td>
      <td>
        <div className={classes.actions} style={{ margin: 0 }}>
          <Button size="xs" variant="outline" aria-expanded={open} onClick={onOpen}>Members</Button>
          <Button size="xs" variant="outline" onClick={onEdit}>Edit</Button>
          {kept ? (
            <Button size="xs" variant="subtle" color="gray" disabled title={kept} aria-label={`Delete: ${kept}`}>Delete</Button>
          ) : (
            <ConfirmButton size="xs" variant="subtle" color="red" confirmLabel="Yes, delete" loading={del.isPending} onConfirm={() => del.mutate()}
              question={`Delete ${c.title}? Its members, rules and follows go with it.`}>
              Delete
            </ConfirmButton>
          )}
        </div>
        {problem && <Alert color="red">{problem}</Alert>}
      </td>
    </tr>
  );
}

/** The collections of journals: a table with create, edit, delete and the rebuild, and one collection's members and rules below it. */
export function AdminCollectionsPage() {
  usePageTitle('Admin: collections');
  const client = useQueryClient();
  const [params, setParams] = useSearchParams();
  const open = params.get('open');
  const [editing, setEditing] = useState<AdminCollection | 'new' | null>(null);
  const [note, setNote] = useState<ReactNode>(null);
  const q = useQuery({ queryKey: ['admin', 'collections'], queryFn: () => listAdminCollections() });
  const rebuild = useMutation({
    mutationFn: rebuildAdminCollections,
    onSuccess: () => {
      setNote(<Alert mt="sm">A rebuild is queued: it creates the website collections and sets the members of the rules.</Alert>);
      client.invalidateQueries({ queryKey: ['admin', 'collections'] });
    },
    onError: (e) => setNote(<Alert color="red" mt="sm">{errMessage(e)}</Alert>),
  });
  const toggle = (slug: string) => setParams((old) => {
    const n = new URLSearchParams(old);
    if (n.get('open') === slug) n.delete('open'); else n.set('open', slug);
    return n;
  }, { replace: true });
  return (
    <div>
      <h1 className={styles.pageTitle}>Collections</h1>
      <p className={classes.muted}>
        A collection groups journals for API users. Curated collections are yours: members by hand, and rules by website.
        Website collections hold all journals of one website; the nightly rebuild makes them.
      </p>
      <div className={classes.actions}>
        <Button onClick={() => setEditing('new')}>New collection</Button>
        <Button variant="outline" loading={rebuild.isPending} onClick={() => { setNote(null); rebuild.mutate(); }}>Rebuild domain collections</Button>
      </div>
      {note}
      <QueryState query={q}>
        {q.data && (q.data.length === 0 ? <p className={classes.muted}>No collections yet.</p> : (
          <div className={classes.tableWrap}>
            <table className={classes.table}>
              <thead><tr><th>Title</th><th>Slug</th><th>Kind</th><th className={classes.num}>Public journals</th><th /></tr></thead>
              <tbody>{q.data.map((c) => (
                <Row key={c.slug} c={c} open={open === c.slug} onOpen={() => toggle(c.slug)} onEdit={() => setEditing(c)} />
              ))}</tbody>
            </table>
          </div>
        ))}
      </QueryState>
      {open && <Members key={open} slug={open} />}
      {editing && <CollectionDialog collection={editing === 'new' ? null : editing} onClose={() => setEditing(null)} />}
    </div>
  );
}
