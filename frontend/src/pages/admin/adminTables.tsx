import { Link, useSearchParams } from 'react-router-dom';
import classes from './admin.module.css';

export type Nested = Record<string, Record<string, number>>;

/** Outer rows by inner columns; with `link`, every count links to the page it returns. */
export function NestedTable({ title, data, link, note }: {
  title: string; data: Nested; link?: (outer: string, inner: string) => string; note?: string;
}) {
  const inner = [...new Set(Object.values(data).flatMap((m) => Object.keys(m)))];
  return (
    <section className={classes.section}>
      <h2>{title}</h2>
      {note && <p className={classes.muted}>{note}</p>}
      <div className={classes.tableWrap}><table className={classes.table}>
        <thead><tr><th />{inner.map((k) => <th key={k} className={classes.num}>{k}</th>)}</tr></thead>
        <tbody>{Object.entries(data).map(([o, m]) => (
          <tr key={o}><th scope="row">{o}</th>{inner.map((k) => (
            <td key={k} className={classes.num}>
              {m[k] === undefined ? '' : link ? <Link to={link(o, k)} className={k === 'DEAD' ? classes.dead : undefined}>{m[k]}</Link> : m[k]}
            </td>))}</tr>))}</tbody>
      </table></div>
    </section>
  );
}

/** A byte count in binary units (1024), one decimal from KB up. */
export function bytesText(n: number): string {
  if (n < 1024) return `${n} B`;
  const units = ['KB', 'MB', 'GB', 'TB', 'PB'];
  let v = n / 1024;
  let u = 0;
  while (v >= 1024 && u < units.length - 1) { v /= 1024; u += 1; }
  return `${v.toFixed(1)} ${units[u]}`;
}

/** Seconds as "0.7 s", "12 s", "3.5 min", "2.1 h". */
export function seconds(s: number | null | undefined): string {
  if (s === null || s === undefined) return '';
  if (s < 10) return `${s.toFixed(1)} s`;
  if (s < 120) return `${Math.round(s)} s`;
  if (s < 7200) return `${(s / 60).toFixed(1)} min`;
  return `${(s / 3600).toFixed(1)} h`;
}

/**
 * The page's tab, kept in the address as `?tab=` so a link or a reload shows the same tab; an unknown or missing value is
 * `fallback`. Choosing a tab keeps the other parameters (the filters) and adds a history entry.
 */
export function useTabParam<T extends string>(tabs: readonly T[], fallback: T): [T, (t: string | null) => void] {
  const [params, setParams] = useSearchParams();
  const v = params.get('tab') as T | null;
  const tab = v && tabs.includes(v) ? v : fallback;
  const set = (t: string | null) => {
    if (!t || !tabs.includes(t as T)) return;
    setParams((old) => { const n = new URLSearchParams(old); n.set('tab', t); n.delete('offset'); return n; });
  };
  return [tab, set];
}
