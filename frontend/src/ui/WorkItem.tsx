import { Fragment } from 'react';
import { Link } from 'react-router-dom';
import type { WorkSummary } from '../api';
import { useDesign } from '../design';
import { JournalLine } from './JournalLine';
import { MetaLine } from './MetaLine';
import { Rule } from './Rule';
import { orderMainNames } from './mainNames';
import { SciName } from './SciName';
import { SciTitle } from './SciTitle';
import type { NameInfo } from './nameStyle';
import classes from './list.module.css';

/**
 * One work in a list: ink rule above, (in design Newspaper the red journal line,) title with its names in italics, meta
 * line, main names with act markers in `orderMainNames`' order (design Newspaper puts the uninomials in one item,
 * separated by commas). The title is an h3 under a section's h2, or an h2 where the list sits right under the page title.
 */
export function WorkItem({ work, headingLevel = 3 }: { work: WorkSummary; headingLevel?: 2 | 3 }) {
  const Title = headingLevel === 2 ? 'h2' : 'h3';
  const info = new Map<number, NameInfo>(work.mainNames.map((n) => [n.id, { rank: n.rank, usageRank: n.usageRank, kind: n.kind }]));
  const anyActs = work.mainNames.some((n) => (n.actTypes ?? []).length > 0);
  const newspaper = useDesign()[0] === 'newspaper';
  const { named, uninomials } = orderMainNames(work.mainNames);
  const sci = (n: (typeof named)[number]) => (
    <SciName name={n.name} rank={n.rank} usageRank={n.usageRank} kind={n.kind} to={`/name/${n.id}`} acts={n.actTypes} />
  );
  return (
    <article>
      <Rule />
      <div className={classes.item}>
        {newspaper ? (
          <JournalLine source={work.source} volume={work.volume} issue={work.issue} pages={work.pages} date={work.publicationDate} year={work.year} />
        ) : null}
        <Title className={classes.title}>
          <Link to={`/work/${work.id}`} lang={work.titleLang || work.language || undefined}>
            {work.title ? <SciTitle title={work.title} mentions={work.titleMentions ?? []} names={info} /> : '(untitled)'}
          </Link>
        </Title>
        {work.titleEn && work.titleEnKind && work.titleEn !== work.title ? (
          <p className={classes.titleEn}>
            <span>{work.titleEnKind === 'MACHINE' ? 'Machine translation' : 'English title'}: </span>
            <span lang="en">{work.titleEn}</span>
          </p>
        ) : null}
        <MetaLine
          authors={work.authors}
          authorCount={work.authorCount}
          source={work.source}
          volume={work.volume}
          issue={work.issue}
          pages={work.pages}
          date={work.publicationDate}
          year={work.year}
          textLevel={work.textLevel}
          journal={!newspaper}
        />
        {named.length + uninomials.length > 0 || work.hasActs ? (
          <ul className={classes.names}>
            {named.map((n) => <li key={n.id}>{sci(n)}</li>)}
            {newspaper && uninomials.length > 0 ? (
              <li>{uninomials.map((n, i) => <Fragment key={n.id}>{i > 0 ? ', ' : null}{sci(n)}</Fragment>)}</li>
            ) : (
              uninomials.map((n) => <li key={n.id}>{sci(n)}</li>)
            )}
            {work.hasActs && !anyActs ? <li className={`gr-act ${classes.newNames}`}>new names</li> : null}
          </ul>
        ) : null}
      </div>
    </article>
  );
}
