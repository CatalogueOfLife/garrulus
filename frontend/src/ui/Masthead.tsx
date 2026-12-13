import { useMediaQuery } from '@mantine/hooks';
import { Link } from 'react-router-dom';
import { AccountMenu } from '../components/AccountMenu';
import { SiteMenu } from '../components/SiteMenu';
import { Mark } from './Mark';
import styles from './masthead.module.css';

/** Today as "Saturday 5 December 2026", in the visitor's time zone. */
export function mastheadDate(now = new Date()): string {
  return now.toLocaleDateString('en-GB', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }).replace(',', '');
}

export function mastheadTagline(journals?: number): string {
  return journals === undefined
    ? 'Names in the literature of biodiversity science, read every day'
    : `Names in the literature of biodiversity science, read every day from ${journals.toLocaleString('en')} journals`;
}

/** Below Mantine's sm breakpoint the site links are a burger (SiteMenu). */
const NARROW = '(max-width: 47.99em)';

/**
 * Design Newspaper's header: the mark and the wordmark, the tagline beside them on the front page, a heavy rule, and the
 * bar of site links and account; the front page adds the date and the number of works on the right, in red. On a narrow
 * screen the burger and the account stand at the right of the wordmark, so the bar holds only the date line (and is left
 * out on the other pages).
 */
export function Masthead({ variant, journals, works }: {
  variant: 'big' | 'compact';
  /** The number of journals read, for the front page's tagline. */
  journals?: number;
  /** The number of works listed, for the front page's bar. */
  works?: number;
}) {
  const big = variant === 'big';
  const Word = big ? 'h1' : 'div';
  const narrow = useMediaQuery(NARROW) ?? false;
  const stat = big ? (
    <p className={styles.stat}>
      <span>{mastheadDate()}</span>
      {works !== undefined ? <span>{works.toLocaleString('en')} works</span> : null}
    </p>
  ) : null;
  return (
    <header className={`${styles.masthead} ${big ? '' : styles.compact}`}>
      <div className={styles.head}>
        <div className={styles.top}>
          <Word className={styles.word}>
            <Link to="/">
              <Mark />
              <span>Garrulus</span>
            </Link>
          </Word>
          {narrow ? (
            <div className={styles.tools} data-testid="masthead-tools">
              <SiteMenu menuPosition="bottom-end" />
              <AccountMenu />
            </div>
          ) : null}
        </div>
        {big ? <p className={styles.tag}>{mastheadTagline(journals)}</p> : null}
      </div>
      {narrow ? (stat ? <div className={styles.bar}>{stat}</div> : null) : (
        <div className={styles.bar}>
          <SiteMenu />
          <AccountMenu />
          {stat}
        </div>
      )}
    </header>
  );
}
