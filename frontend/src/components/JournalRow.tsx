import { Anchor } from '@mantine/core';
import { Link } from 'react-router-dom';
import type { SourceItem } from '../api';
import styles from '../ui/pages.module.css';
import { sentence } from '../ui/sentence';
import { levelLabel } from '../ui/tierLabel';
import { CeasedBadge } from './CeasedBadge';

/** A journal in a list: title, papers a year, the level, access model, publisher and facts, and a note when it has ceased. */
export function JournalRow({ s }: { s: SourceItem }) {
  const facts = [
    s.speciesPerWork != null ? `${s.speciesPerWork.toFixed(1)} species per paper` : null,
    s.actShare != null && s.actShare > 0 ? `${Math.round(s.actShare * 100)}% with nomenclatural acts` : null,
  ];
  return (
    <li>
      <div className={styles.rowLine}>
        <Anchor component={Link} to={`/source/${s.id}`} underline="hover" className={styles.rowTitle}>{s.title}</Anchor>
        {s.worksPerYear != null ? <span className={styles.rowCount}>{s.worksPerYear} papers a year</span> : null}
      </div>
      <p className={styles.rowMeta}>{[s.level ? levelLabel(s.level) : null, sentence(s.oaModel), s.publisher, ...facts].filter(Boolean).join(' · ')}</p>
      <CeasedBadge status={s.publicationStatus} lastIssueYear={s.lastIssueYear} continuedBy={s.continuedBy} />
    </li>
  );
}
