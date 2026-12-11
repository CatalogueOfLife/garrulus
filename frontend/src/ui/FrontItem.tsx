import { Fragment } from 'react';
import { Link } from 'react-router-dom';
import type { TaxGroup, WorkSummary } from '../api';
import { TaxGroupIcon } from '../components/TaxGroupIcon';
import { JournalLine } from './JournalLine';
import { orderMainNames } from './mainNames';
import { SciName } from './SciName';
import { SciTitle } from './SciTitle';
import type { NameInfo } from './nameStyle';
import classes from './frontPage.module.css';

/**
 * At most this many lines of main names under a column's headline, the uninomials' line counting as one and holding at
 * most this many names; the work page has them all.
 */
const MAX_NAMES = 5;

const TEXT_LEVEL: Record<string, string> = { FULLTEXT: 'Full text', ABSTRACT_ONLY: 'Abstract', TITLE_ONLY: 'Title only' };

/**
 * One work on design Newspaper's front page, a newspaper column: the journal line in red, the headline, the authors in
 * italic, the main names under a soft rule (names with acts and their markers, bi- and trinomials, one line each, then
 * the uninomials by rank, most specific first, on one line, separated by commas; `orderMainNames`), and the text level. `lead` is the first
 * story of the page, `second` its two neighbours in the lead row, `feature` the wide story under them.
 */
export function FrontItem({ work, size = 'column' }: { work: WorkSummary; size?: 'lead' | 'second' | 'feature' | 'column' }) {
  const info = new Map<number, NameInfo>(work.mainNames.map((n) => [n.id, { rank: n.rank, usageRank: n.usageRank, kind: n.kind }]));
  const anyActs = work.mainNames.some((n) => (n.actTypes ?? []).length > 0);
  const authors = work.authors.join(', ') + (work.authorCount > work.authors.length ? ' et al.' : '');
  const level = work.textLevel ? TEXT_LEVEL[work.textLevel] : undefined;
  const { named, uninomials } = orderMainNames(work.mainNames);
  const shownNamed = named.slice(0, MAX_NAMES);
  const shownUni = shownNamed.length < MAX_NAMES ? uninomials.slice(0, MAX_NAMES) : [];
  const hidden = named.length + uninomials.length - shownNamed.length - shownUni.length;
  return (
    <article className={classes.item} data-size={size}>
      <JournalLine source={work.source} volume={work.volume} issue={work.issue} date={work.publicationDate} year={work.year} />
      <h3 className={classes.headline}>
        <Link to={`/work/${work.id}`} lang={work.titleLang || work.language || undefined}>
          {work.title ? <SciTitle title={work.title} mentions={work.titleMentions ?? []} names={info} /> : '(untitled)'}
        </Link>
      </h3>
      {work.titleEn && work.titleEnKind && work.titleEn !== work.title ? (
        <p className={classes.titleEn}>
          <span>{work.titleEnKind === 'MACHINE' ? 'Machine translation' : 'English title'}: </span>
          <span lang="en">{work.titleEn}</span>
        </p>
      ) : null}
      {authors ? <p className={classes.by}>{authors}</p> : null}
      {named.length + uninomials.length > 0 || work.hasActs ? (
        <ul className={classes.names}>
          {shownNamed.map((n) => (
            <li key={n.id}>
              <SciName name={n.name} rank={n.rank} usageRank={n.usageRank} kind={n.kind} to={`/name/${n.id}`} acts={n.actTypes} />
            </li>
          ))}
          {shownUni.length > 0 ? (
            <li>
              {shownUni.map((n, i) => (
                <Fragment key={n.id}>
                  {i > 0 ? ', ' : null}
                  <SciName name={n.name} rank={n.rank} usageRank={n.usageRank} kind={n.kind} to={`/name/${n.id}`} />
                </Fragment>
              ))}
            </li>
          ) : null}
          {hidden > 0 ? (
            <li className={classes.more}><Link to={`/work/${work.id}`}>and {hidden} more</Link></li>
          ) : null}
          {work.hasActs && !anyActs ? <li className="gr-act-mark">new names</li> : null}
        </ul>
      ) : null}
      {level ? <p className={classes.level}>{level}</p> : null}
    </article>
  );
}

/** At most this many group icons beside a brief. */
const MAX_ICONS = 2;

/**
 * The most specific of a work's groups (work.taxgroups holds each with its ancestors): those no other group of the work
 * names as its parent, in the vocabulary's order.
 */
export function leafGroups(names: string[] | undefined, vocab: TaxGroup[]): TaxGroup[] {
  const have = new Set(names ?? []);
  const groups = vocab.filter((g) => have.has(g.name));
  const parents = new Set(groups.flatMap((g) => g.parents));
  return groups.filter((g) => !parents.has(g.name));
}

/** One work "in brief": the icons of its groups, the red journal line and the headline, nothing more. */
export function BriefItem({ work, taxGroups }: { work: WorkSummary; taxGroups: TaxGroup[] }) {
  const info = new Map<number, NameInfo>(work.mainNames.map((n) => [n.id, { rank: n.rank, usageRank: n.usageRank, kind: n.kind }]));
  const groups = leafGroups(work.taxgroups, taxGroups).slice(0, MAX_ICONS);
  return (
    <article className={classes.brief}>
      <span className={classes.briefIcons} role={groups.length ? 'img' : undefined}
        aria-label={groups.length ? groups.map((g) => g.name).join(', ') : undefined} title={groups.map((g) => g.name).join(', ') || undefined}>
        {groups.map((g) => <TaxGroupIcon key={g.name} group={g} size={22} />)}
      </span>
      <div className={classes.briefText}>
        <JournalLine source={work.source} date={work.publicationDate} year={work.year} />
        <h4 className={classes.briefHead}>
          <Link to={`/work/${work.id}`} lang={work.titleLang || work.language || undefined}>
            {work.title ? <SciTitle title={work.title} mentions={work.titleMentions ?? []} names={info} /> : '(untitled)'}
          </Link>
        </h4>
      </div>
    </article>
  );
}
