import { Fragment } from 'react';
import { Alert, Anchor, Loader, Text } from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { ALL_WORKS, getName, searchWorks } from '../api';
import { FollowActions } from '../components/FollowActions';
import { Section } from '../components/Section';
import { rootFirst } from '../components/ClassificationPath';
import { withMentionedIn } from '../components/MentionedInFilter';
import { MentionedInFacet } from '../components/MentionedInFacet';
import { WorkList } from '../components/WorkList';
import { YearBars } from '../components/YearBars';
import { DetailHead } from '../ui/DetailHead';
import { formatDate } from '../ui/MetaLine';
import { NotFound, isNotFound, loadFailed } from '../ui/NotFound';
import { SciName } from '../ui/SciName';
import { SideColumn } from '../ui/SideColumn';
import { words } from '../ui/sentence';
import list from '../ui/list.module.css';
import classes from '../ui/detail.module.css';
import frame from '../ui/frame.module.css';
import { useDesign } from '../design';
import { usePageTitle } from '../usePageTitle';

export function NamePage() {
  const { id = '' } = useParams();
  const [params, setParams] = useSearchParams();
  const mentionedIn = params.getAll('mentionedIn').filter(Boolean);
  const setMentioned = (v: string[]) => setParams((p) => { const n = new URLSearchParams(p); n.delete('mentionedIn'); v.forEach((x) => n.append('mentionedIn', x)); return n; });
  const name = useQuery({ queryKey: ['name', id], queryFn: () => getName(id) });
  const works = useQuery({ queryKey: ['name-works', id, mentionedIn], queryFn: () => searchWorks({ name: id, limit: '20', mentionedIn }, ['mentionedIn']) });
  const n = name.data;
  const [design] = useDesign();
  usePageTitle(n?.name ?? `Name ${id}`);

  if (loadFailed(name)) {
    return isNotFound(name.error)
      ? <NotFound title="Name not found">There is no name at this address.</NotFound>
      : <Alert color="red">{(name.error as Error).message}</Alert>;
  }
  if (!n) return <Loader size="sm" />;
  const m = n.match;
  const synonym = m?.acceptedId && m.acceptedId !== m.usageId;
  const first = n.firstAppearance;
  const newspaper = design === 'newspaper';
  // the classification shortened to its kingdom (else its root) and the parent: "Animalia … Trombellidae"
  const path = rootFirst((m?.classification ?? []).filter((c) => c.name));
  const top = path.find((c) => c.rank?.toLowerCase() === 'kingdom') ?? path[0];
  const ends = path.length ? [...new Set([top, path[path.length - 1]])] : [];

  return (
    <article>
      <DetailHead
        title={<SciName name={n.name} rank={n.rank} kind={n.kind} />}
        parts={[words(n.rank), n.kind === 'OTU' ? n.kind : words(n.kind)]}
        actions={<FollowActions type="NAME" target={String(n.id)} label={n.name} feed={withMentionedIn(`/feeds/name/${n.id}.atom`, mentionedIn)} mentionedIn={mentionedIn} />}
      />

      <section aria-label="Match in COL" className={classes.matchRow}>
        <span className={classes.matchLabel}>Match in COL:</span>{' '}
        {m?.usageId ? (
          <>
            {/* a synonym has no page of its own: its accepted taxon is linked behind the status */}
            <SciName name={m.usageName || m.usageId} rank={m.rank} to={synonym ? undefined : `/taxon/${m.usageId}`} />
            {m.rank ? <> ({words(m.rank)})</> : null}
            {m.status ? <> · {words(m.status)}</> : null}
            {synonym ? <> · <Link to={`/taxon/${m.acceptedId}`}>accepted taxon</Link></> : null}
            {ends.length ? <> · {ends.map((c, i) => (
              <Fragment key={c.id ?? c.name}>
                {i > 0 ? ' … ' : null}
                <SciName name={c.name!} rank={c.rank} to={c.id ? `/taxon/${c.id}` : undefined} />
              </Fragment>
            ))}</> : null}
          </>
        ) : 'not matched to the Catalogue of Life.'}
      </section>

      <div className={`${list.page} ${classes.body}`}>
        <div className={list.mainCol}>
          <Section title="First appearance">
            {first ? (
              <Text>
                <Anchor component={Link} to={`/work/${first.workId}`}>{first.title || `Work ${first.workId}`}</Anchor>
                {first.publicationDate ? <span className={newspaper ? frame.journalDate : classes.muted}> · {formatDate(first.publicationDate)}</span> : null}
              </Text>
            ) : <Text c="dimmed">Not seen in any paper yet.</Text>}
          </Section>

          <Section title="Papers naming this name">
            {loadFailed(works) ? <Alert color="red">{(works.error as Error).message}</Alert>
              : works.data ? (works.data.results.length ? <WorkList works={works.data.results} /> : <Text c="dimmed">No papers yet.</Text>)
              : <Loader size="sm" />}
            {works.data && works.data.total > works.data.results.length ? (
              <p className={classes.more}>
                {/* every work: the search lists only works with a main name by default */}
                <Link to={`/?name=${encodeURIComponent(id)}&hasNames=${ALL_WORKS}${mentionedIn.map((m) => `&mentionedIn=${m}`).join('')}`}>All {works.data.total} papers</Link>
              </p>
            ) : null}
          </Section>
        </div>

        <SideColumn lede={<>
          A name as written in papers.{' '}
          <Anchor component={Link} to="/about#names" inherit>What is this?</Anchor>
        </>}>
          <MentionedInFacet counts={works.data?.facets.mentionedIn} value={mentionedIn} onChange={setMentioned} />
          <Section title="Papers per year">
            <YearBars years={n.timeline} />
          </Section>
        </SideColumn>
      </div>
    </article>
  );
}
