import { Link } from 'react-router-dom';
import type { WorkSummary } from '../api';
import { formatDate } from './MetaLine';
import { SciName } from './SciName';
import { SciTitle } from './SciTitle';
import type { NameInfo } from './nameStyle';
import classes from './frontPage.module.css';

/** At most this many main names under a column's headline; the work page has them all. */
const MAX_NAMES = 5;

const TEXT_LEVEL: Record<string, string> = { FULLTEXT: 'Full text', ABSTRACT_ONLY: 'Abstract' };

/** The journal line: "ZooKeys 1297, 16 Nov 2026". */
function JournalLine({ work }: { work: WorkSummary }) {
  const issue = `${work.volume ?? ''}${work.issue ? `(${work.issue})` : ''}`;
  const when = work.publicationDate ? formatDate(work.publicationDate) : work.year != null ? String(work.year) : '';
  const tail = [issue, when].filter(Boolean);
  if (!work.source && !tail.length) return null;
  return (
    <p className={classes.journal}>
      {work.source ? <Link to={`/source/${work.source.id}`}>{work.source.title}</Link> : null}
      {work.source && issue ? ' ' : ''}
      {issue}
      {when ? `${work.source || issue ? ', ' : ''}${when}` : ''}
    </p>
  );
}

/**
 * One work on design Newspaper's front page, a newspaper column: the journal line in red, the headline, the authors in
 * italic, the main names with their act markers under a soft rule, and the text level. `lead` is the first story of
 * the page, `second` its two neighbours in the lead row.
 */
export function FrontItem({ work, size = 'column' }: { work: WorkSummary; size?: 'lead' | 'second' | 'column' }) {
  const info = new Map<number, NameInfo>(work.mainNames.map((n) => [n.id, { rank: n.rank, usageRank: n.usageRank, kind: n.kind }]));
  const anyActs = work.mainNames.some((n) => (n.actTypes ?? []).length > 0);
  const authors = work.authors.join(', ') + (work.authorCount > work.authors.length ? ' et al.' : '');
  const level = work.textLevel ? TEXT_LEVEL[work.textLevel] : undefined;
  return (
    <article className={classes.item} data-size={size}>
      <JournalLine work={work} />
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
      {work.mainNames.length > 0 || work.hasActs ? (
        <ul className={classes.names}>
          {work.mainNames.slice(0, MAX_NAMES).map((n) => (
            <li key={n.id}>
              <SciName name={n.name} rank={n.rank} usageRank={n.usageRank} kind={n.kind} to={`/name/${n.id}`} acts={n.actTypes} />
            </li>
          ))}
          {work.mainNames.length > MAX_NAMES ? (
            <li className={classes.more}><Link to={`/work/${work.id}`}>and {work.mainNames.length - MAX_NAMES} more</Link></li>
          ) : null}
          {work.hasActs && !anyActs ? <li className="gr-act-mark">new names</li> : null}
        </ul>
      ) : null}
      {level ? <p className={classes.level}>{level}</p> : null}
    </article>
  );
}
