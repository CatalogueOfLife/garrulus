import { Popover } from '@mantine/core';
import type { Provenance } from '../api';
import { formatDate } from '../ui/MetaLine';
import classes from '../ui/work.module.css';

/** J-STAGE's terms ask for this credit, linked to J-STAGE, wherever its information is shown. */
export const JSTAGE_HOME = 'https://www.jstage.jst.go.jp/browse/-char/en';

const ROLE: Record<string, string> = { metadata: 'metadata', abstract: 'abstract', fulltext: 'full text' };

/**
 * A small "Sources" label that opens the harvest layers which found the work, with when they first saw it, the link
 * to their record (only where there is one) and what each gave, then the abstract and full text that came from
 * elsewhere. A legacy work without layers shows nothing. A work J-STAGE gave carries "Powered by J-STAGE" beside it.
 */
export function WorkSources({ provenance }: { provenance?: Provenance | null }) {
  if (!provenance?.layers?.length) return null;
  const { layers, abstract, fulltext } = provenance;
  return (
    <div className={classes.sources}>
      <Popover position="bottom-start" withinPortal trapFocus returnFocus>
        <Popover.Target>
          <button type="button" className={classes.sourcesButton}>Sources</button>
        </Popover.Target>
        <Popover.Dropdown className={classes.sourcesDropdown}>
          <ul className={classes.sourcesList} aria-label="Sources of this work">
            {layers.map((l) => (
              <li key={l.layer}>
                <span className={classes.sourceLabel}>{l.label}</span>
                {' '}
                <span>first seen <time dateTime={l.firstSeen}>{formatDate(l.firstSeen)}</time></span>
                {l.url && /^https?:\/\//i.test(l.url)
                  ? <>{' '}<a href={l.url} target="_blank" rel="noopener noreferrer" aria-label={`${l.label} record`}>record</a></>
                  : null}
                {l.roles.length ? <>{' '}<span>({l.roles.map((r) => ROLE[r] ?? r).join(', ')})</span></> : null}
              </li>
            ))}
          </ul>
          {abstract ? <p className={classes.sourcesNote}>Abstract from {abstract}</p> : null}
          {fulltext ? <p className={classes.sourcesNote}>Full text from {fulltext}</p> : null}
        </Popover.Dropdown>
      </Popover>
      {layers.some((l) => l.layer === 'JSTAGE')
        ? <a className={classes.poweredBy} href={JSTAGE_HOME}>Powered by J-STAGE</a>
        : null}
    </div>
  );
}
