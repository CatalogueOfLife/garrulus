import { Fragment } from 'react';
import { Link } from 'react-router-dom';
import { DESIGNS, useDesign } from '../design';
import { Rule } from './Rule';
import styles from './frame.module.css';

const REPO = 'https://github.com/CatalogueOfLife/garrulus';
// typeof, not the bare name: a Vite config without the define (a scratch dev config) must not break the page
const BUILT_FROM = typeof __APP_COMMIT__ === 'string' ? __APP_COMMIT__ : '';

/** The commit the page was built from, as a short hash linking to it; nothing when the build did not know it. */
export function Version({ commit = BUILT_FROM }: { commit?: string }) {
  if (!/^[0-9a-f]{7,40}$/i.test(commit)) return null;
  return <a href={`${REPO}/commit/${commit}`} title={`Built from commit ${commit}`}>Version {commit.slice(0, 7)}</a>;
}

/** The visitor's choice of design, kept in the browser: two link-like buttons, the current one underlined in red. */
export function DesignSwitch() {
  const [design, setDesign] = useDesign();
  return (
    <span role="group" aria-label="Design" className={styles.designSwitch}>
      <span>Design: </span>
      {DESIGNS.map((d, i) => (
        <Fragment key={d.value}>
          {i > 0 ? ' · ' : null}
          <button type="button" aria-pressed={design === d.value} onClick={() => setDesign(d.value)}>{d.label}</button>
        </Fragment>
      ))}
    </span>
  );
}

export function Footer() {
  return (
    <footer className={styles.footer}>
      <Rule />
      <div className={styles.footerLine}>
        <a href="https://www.catalogueoflife.org">Garrulus, part of the Catalogue of Life</a>
        <Link to="/about">About</Link>
        <Link to="/about#contact">Contact</Link>
        <Link to="/attributions">Attributions</Link>
        <Link to="/protocols">Protocols</Link>
        <a href="/api/openapi.yaml">API</a>
        <Version />
        <DesignSwitch />
      </div>
    </footer>
  );
}
