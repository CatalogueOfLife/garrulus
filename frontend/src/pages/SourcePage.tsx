import { Alert, Loader, Text } from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { useEffect } from 'react';
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { ALL_WORKS, getSource, getTaxGroups, searchWorks } from '../api';
import { CeasedBadge } from '../components/CeasedBadge';
import { IdentifierLinks } from '../components/IdentifierLinks';
import { LanguageBreakdown } from '../components/LanguageBreakdown';
import { FollowActions } from '../components/FollowActions';
import { Section } from '../components/Section';
import { TaxGroupIcon } from '../components/TaxGroupIcon';
import { YearBars } from '../components/YearBars';
import { withMentionedIn } from '../components/MentionedInFilter';
import { MentionedInFacet } from '../components/MentionedInFacet';
import { FacetGroup } from '../ui/FacetGroup';
import { TaxonTreeFacet } from '../components/TaxonTreeFacet';
import { WorkList } from '../components/WorkList';
import { DetailHead } from '../ui/DetailHead';
import { NotFound, isNotFound, loadFailed } from '../ui/NotFound';
import { SideColumn } from '../ui/SideColumn';
import { StatRows, type StatRow } from '../ui/StatRows';
import { sentence } from '../ui/sentence';
import { levelLabel } from '../ui/tierLabel';
import list from '../ui/list.module.css';
import classes from '../ui/detail.module.css';
import { usePageTitle } from '../usePageTitle';
import { disciplineLabel, useDisciplines } from '../disciplines';
import { countryName } from '../countries';
import { HomepageLink, homepageHost } from '../components/HomepageLink';
import { useMe } from '../auth/useMe';

const pct = (share: number) => `${Math.round(share * 100)}%`;

type ShowKey = 'hasNames' | 'hasActs' | 'hasSpecies';
/** The journal page's own toggles: works with a scientific name, with acts, naming a species or below (as the levels count). */
const SHOW: { key: ShowKey; label: string }[] = [
  { key: 'hasNames', label: 'With scientific names' },
  { key: 'hasActs', label: 'With nomenclatural acts' },
  { key: 'hasSpecies', label: 'Naming species' },
];

export function SourcePage() {
  const { id = '' } = useParams();
  const [params, setParams] = useSearchParams();
  const mentionedIn = params.getAll('mentionedIn').filter(Boolean);
  const language = params.getAll('language').filter(Boolean);
  // the "Show papers" toggles and a year picked in the chart: none of them is known to feeds and follows
  const flags = SHOW.filter((f) => params.get(f.key) === 'true').map((f) => f.key);
  const year = Number(params.get('year')) || undefined;
  // the taxon opened in the journal's taxon tree
  const taxon = params.get('taxon') || undefined;
  const noFollow = language.length > 0 || flags.length > 0 || year !== undefined || taxon !== undefined;
  const filtered = mentionedIn.length > 0 || noFollow;
  const setParam = (key: string, v: string | undefined) => setParams((p) => {
    const n = new URLSearchParams(p);
    if (v === undefined) n.delete(key); else n.set(key, v);
    return n;
  });
  const setList = (key: 'mentionedIn' | 'language', v: string[]) => setParams((p) => {
    const n = new URLSearchParams(p);
    n.delete(key);
    v.forEach((x) => n.append(key, x));
    return n;
  });
  const flagFilter = Object.fromEntries(flags.map((k) => [k, 'true']));
  const yearFilter = year ? { yearFrom: String(year), yearTo: String(year) } : {};
  const works = useQuery({
    queryKey: ['source-works', id, mentionedIn, language, flags, year, taxon],
    queryFn: ({ signal }) => searchWorks({ source: id, limit: '10', taxon, mentionedIn, language, ...flagFilter, ...yearFilter }, ['mentionedIn'], signal),
  });
  // the search page with the same filters; it lists named works by default, so "all" is said when that is not chosen here
  const allLink = new URLSearchParams({ source: id });
  if (!flags.includes('hasNames')) allLink.set('hasNames', ALL_WORKS);
  if (taxon) allLink.set('taxon', taxon);
  mentionedIn.forEach((m) => allLink.append('mentionedIn', m));
  language.forEach((l) => allLink.append('language', l));
  if (flags.includes('hasActs')) allLink.set('hasActs', 'true');
  if (flags.includes('hasSpecies')) allLink.set('hasSpecies', 'true');
  if (year) { allLink.set('yearFrom', String(year)); allLink.set('yearTo', String(year)); }
  const me = useMe();
  const source = useQuery({ queryKey: ['source', id], queryFn: () => getSource(id) });
  const groups = useQuery({ queryKey: ['taxgroups'], queryFn: getTaxGroups, staleTime: Infinity });
  const disciplines = useDisciplines();
  const s = source.data;
  // a merged journal's address answers the survivor (with its own id): show that address instead
  const navigate = useNavigate();
  const { search } = useLocation();
  const survivor = s && String(s.id) !== id ? s.id : null;
  useEffect(() => {
    if (survivor !== null) navigate(`/source/${survivor}${search}`, { replace: true });
  }, [survivor, search, navigate]);
  usePageTitle(s?.title ?? `Journal ${id}`);

  if (loadFailed(source)) {
    return isNotFound(source.error)
      ? <NotFound title="Journal not found">There is no journal at this address.</NotFound>
      : <Alert color="red">{(source.error as Error).message}</Alert>;
  }
  if (!s) return <Loader size="sm" />;

  const icon = (name: string) => groups.data?.find((g) => g.name === name)?.icon
    ?? `https://api.checklistbank.org/vocab/taxgroup/${encodeURIComponent(name)}/icon.svg`;
  const shares = Object.entries(s.taxgroupShares ?? {}).sort((a, b) => b[1] - a[1]);
  const shown = shares.length ? shares.map(([g, v]) => ({ name: g, share: v as number | null }))
    : s.taxgroups.map((g) => ({ name: g, share: null }));

  const cat: StatRow[] = [];
  if (s.codes.length) cat.push({ label: 'Nomenclatural codes', value: s.codes.map(sentence).join(', ') });
  if (s.level) cat.push({ label: 'Level', value: levelLabel(s.level) });
  if (s.oaModel) cat.push({ label: 'Open access', value: sentence(s.oaModel) });
  if (s.country) cat.push({ label: 'Country', value: <span title={s.country}>{countryName(s.country)}</span> });
  if (s.worksPerYear != null) cat.push({ label: 'Papers per year', value: Math.round(s.worksPerYear) });
  if (s.speciesPerWork != null) cat.push({ label: 'Species per paper', value: Math.round(s.speciesPerWork * 10) / 10 });
  if (s.actShare != null) cat.push({ label: 'Papers with acts', value: pct(s.actShare) });

  return (
    <article>
      <DetailHead
        title={s.title}
        parts={[s.publisher, s.issnL && `ISSN-L ${s.issnL}`, homepageHost(s.homepage) && <HomepageLink url={s.homepage} />]}
        actions={!noFollow
          ? <FollowActions type="SOURCE" target={String(s.id)} label={s.title} feed={withMentionedIn(`/feeds/source/${s.id}.atom`, mentionedIn)} mentionedIn={mentionedIn} />
          : undefined}
      />

      {noFollow ? <Text size="sm" c="dimmed">Feeds and follows do not use these filters.</Text> : null}

      <IdentifierLinks identifiers={s.identifiers} />

      {s.collections?.length ? (
        <p className={classes.matchRow}>
          <span className={classes.matchLabel}>Collections:</span>{' '}
          {s.collections.map((c, i) => (
            <span key={c.slug}>{i > 0 ? ', ' : null}<Link to={`/collection/${encodeURIComponent(c.slug)}`}>{c.title}</Link></span>
          ))}
        </p>
      ) : null}

      {me.data?.admin ? (
        <p className={classes.more}><Link to={`/admin/journals/${s.id}`}>Admin page</Link></p>
      ) : null}

      <CeasedBadge status={s.publicationStatus} lastIssueYear={s.lastIssueYear} continuedBy={s.continuedBy} />

      <div className={`${list.page} ${classes.body}`}>
        <div className={list.mainCol}>
          <Section title="Recent papers">
            {(() => {
              const list = filtered ? works.data?.results : s.recentWorks;
              if (filtered && loadFailed(works)) return <Alert color="red">{(works.error as Error).message}</Alert>;
              if (!list) return <Loader size="sm" />;
              const total = filtered && works.data ? <Text size="sm" c="dimmed" mb="xs">
                {works.data.total.toLocaleString('en')} {works.data.total === 1 ? 'paper' : 'papers'}{year ? ` of ${year}` : ''}
              </Text> : null;
              return list.length ? <>{total}<WorkList works={list} /></>
                : <Text c="dimmed">{filtered ? 'No papers match these filters.' : 'No papers yet.'}</Text>;
            })()}
            <p className={classes.more}>
              <Link to={`/?${allLink}`}>All papers of this journal</Link>
            </p>
          </Section>
        </div>

        <SideColumn>
          <Section title="Categorisation">
            <StatRows rows={cat} />
            {s.subfields.length ? (
              <>
                <p id="source-subfields" className={classes.listLabel}>Disciplines</p>
                <ul className={classes.plain} aria-labelledby="source-subfields">
                  {s.subfields.map((f) => (
                    <li key={f} title={f} className={f === s.primarySubfield ? classes.primary : undefined}>
                      {disciplineLabel(f, disciplines.data)}
                      {f === s.primarySubfield ? <span className={classes.muted}> (primary)</span> : null}
                    </li>
                  ))}
                </ul>
                {disciplines.isError ? <Text size="sm" c="dimmed">Discipline names are not available now; codes are shown.</Text> : null}
              </>
            ) : null}
          </Section>

          <Section title="Papers per year">
            <YearBars years={s.years} range={year ? { from: year, to: year } : undefined}
              onSelect={(y) => setParam('year', y === undefined ? undefined : String(y))} />
          </Section>

          <div className={list.sideFacet}>
            <FacetGroup title="Show papers" current={flags}
              onSelect={(_, row) => setParam(row, flags.includes(row as ShowKey) ? undefined : 'true')}
              items={SHOW.map((f) => ({ value: f.key, label: f.label }))} />
          </div>

          <TaxonTreeFacet side source={id} focus={taxon} acts={flags.includes('hasActs')} onFocus={(t) => setParam('taxon', t)}
            note={flags.includes('hasActs')
              ? 'Papers of this journal with a nomenclatural act on a name of each taxon, all years.'
              : 'Papers of this journal naming each taxon, all years.'} />

          <Section title="Taxonomic groups">
            {shown.length ? (
              <ul className={classes.plain}>
                {shown.map((g) => (
                  <li key={g.name}>
                    <span className={classes.group}>
                      <TaxGroupIcon group={{ name: g.name, icon: icon(g.name) }} />
                      <span>{g.name}</span>
                    </span>
                    {g.share !== null ? <span className={classes.muted}> {pct(g.share)}</span> : null}
                  </li>
                ))}
              </ul>
            ) : <Text c="dimmed">No taxonomic groups recorded.</Text>}
          </Section>

          <MentionedInFacet counts={works.data?.facets.mentionedIn} value={mentionedIn}
            onChange={(v) => setList('mentionedIn', v)} />

          {s.languages?.length || language.length ? (
            <Section title="Languages">
              <LanguageBreakdown languages={s.languages} current={language[0]}
                onSelect={(v) => setList('language', v ? [v] : [])} />
            </Section>
          ) : null}
        </SideColumn>
      </div>
    </article>
  );
}
