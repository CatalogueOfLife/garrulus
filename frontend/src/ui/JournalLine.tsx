import { Link } from 'react-router-dom';
import type { SourceRef } from '../api';
import { formatDate } from './MetaLine';
import styles from './frame.module.css';

export interface JournalLineProps {
  source?: SourceRef | null;
  volume?: string | null;
  issue?: string | null;
  pages?: string | null;
  /** Publication date, a calendar date (yyyy-mm-dd). */
  date?: string | null;
  year?: number | null;
}

/**
 * Design Newspaper's journal line, set in red above a headline: "ZooKeys 1297(3): 311–337, 16 Nov 2026". The front
 * page, the work lists and the work page all show the journal and the date this way; in Archive they stay in the grey
 * meta line.
 */
export function JournalLine({ source, volume, issue, pages, date, year }: JournalLineProps) {
  const where = `${volume ?? ''}${issue ? `(${issue})` : ''}${pages ? `${volume || issue ? ': ' : ''}${pages.replace(/-/g, '–')}` : ''}`;
  const when = date ? formatDate(date) : year != null ? String(year) : '';
  if (!source && !where && !when) return null;
  return (
    <p className={styles.journal}>
      {source ? <Link to={`/source/${source.id}`}>{source.title}</Link> : null}
      {source && where ? ' ' : ''}
      {where}
      {when ? `${source || where ? ', ' : ''}${when}` : ''}
    </p>
  );
}
