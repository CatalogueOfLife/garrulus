import type { NameDetail } from '../api';
import { SciName } from '../ui/SciName';
import { rankIndex, rootFirst } from './ClassificationPath';
import classes from '../ui/work.module.css';
import list from '../ui/list.module.css';

/** A taxon of the tree (from a classification or a placement) and the names of the work placed exactly on it. */
export interface TreeNode {
  key: string;
  taxon?: { id?: string | null; name: string; rank?: string | null; status?: string | null };
  names: NameDetail[];
  children: TreeNode[];
}

const norm = (s?: string | null) => (s ?? '').trim().toLowerCase();

/** A COL usage status of a synonym (synonym, ambiguous synonym). */
const isSynonym = (status?: string | null) => norm(status).includes('synonym');

/**
 * The placed names of a work in one tree of their COL classifications. A name matched to a taxon of the same name
 * (the usage name may carry the authorship) is that taxon's node; any other name (placed on its genus, a synonym, a
 * verbatim placement) hangs below its taxon as a leaf. Names without any placement are left out.
 */
export function buildNameTree(names: NameDetail[]): TreeNode {
  const root: TreeNode = { key: '', names: [], children: [] };
  const childOf = (parent: TreeNode, key: string, make: () => TreeNode) => {
    let c = parent.children.find((x) => x.key === key);
    if (!c) {
      c = make();
      parent.children.push(c);
    }
    return c;
  };
  for (const n of names) {
    const chain: NonNullable<TreeNode['taxon']>[] = rootFirst(n.classification.filter((c) => c.name))
      .map((c) => ({ id: c.id, name: c.name!, rank: c.rank }));
    if (n.usageId || n.usageName) {
      chain.push({ id: n.usageId, name: n.usageName || n.usageId!, rank: n.usageRank, status: n.usageStatus });
    }
    if (!chain.length) continue;
    let node = root;
    for (const t of chain) {
      const key = t.id ? `id:${t.id}` : `n:${norm(t.rank)}|${norm(t.name)}`;
      node = childOf(node, key, () => ({ key, taxon: t, names: [], children: [] }));
    }
    const usage = norm(n.usageName);
    const same = (n.usageId || n.usageName) && n.placementMethod === 'MATCH'
      && (usage === norm(n.name) || usage.startsWith(`${norm(n.name)} `));
    if (same) node.names.push(n);
    else node.children.push({ key: `name:${n.id}`, names: [n], children: [] });
  }
  return root;
}

const order = (a: TreeNode, b: TreeNode) => {
  const ra = rankIndex(a.taxon?.rank ?? a.names[0]?.rank);
  const rb = rankIndex(b.taxon?.rank ?? b.names[0]?.rank);
  if (ra !== rb) return (ra < 0 ? 999 : ra) - (rb < 0 ? 999 : rb);
  return (a.taxon?.name ?? a.names[0]?.name ?? '').localeCompare(b.taxon?.name ?? b.names[0]?.name ?? '');
};

/**
 * The shared root on one line: taxa without names of the work, each with one child, joined while the next one has no
 * name of the work either. The first taxon with a name of the work starts its own row below.
 */
function chainFrom(node: TreeNode): TreeNode[] {
  const chain = [node];
  let last = node;
  while (!last.names.length && last.children.length === 1 && !last.children[0].names.length) {
    last = last.children[0];
    chain.push(last);
  }
  return chain;
}

/** The mark of a main subject of the work: an asterisk, read out as words. */
export function MainSubjectMark() {
  return (
    <>
      <span className={classes.mainMark} aria-hidden title="Main subject">*</span>
      <span className={list.srOnly}> (main subject)</span>
    </>
  );
}

/**
 * The mark of a name not found in COL itself and placed by the article's verbatim classification (VERBATIM_CONTEXT):
 * it hangs below the lowest taxon of that classification COL knows.
 */
export function VerbatimMark() {
  return (
    <>
      <span className={classes.mainMark} aria-hidden title="Placed by the article's classification">°</span>
      <span className={list.srOnly}> (placed by the article's classification)</span>
    </>
  );
}

/** The mark of a synonym, before its name as in COL: an equals sign, read out as a word after the name. */
function SynonymMark() {
  return <span className={classes.treeTaxon} aria-hidden title="Synonym">= </span>;
}

const SynonymWord = () => <span className={list.srOnly}> (synonym)</span>;

/** The legend of the marks used in a list, under it; nothing when none is used. */
export function MarkLegend({ names }: { names: NameDetail[] }) {
  const main = names.some((n) => n.mainSubject);
  const verbatim = names.some((n) => n.placementMethod === 'VERBATIM_CONTEXT');
  if (!main && !verbatim) return null;
  return (
    <div className={classes.treeLegend}>
      {main ? <p><span aria-hidden>* </span>Main subject of the paper</p> : null}
      {verbatim ? <p><span aria-hidden>° </span>Not found in COL; placed by the article's own classification</p> : null}
    </div>
  );
}

function Found({ n }: { n: NameDetail }) {
  return (
    <span className={classes.treeName}>
      {isSynonym(n.usageStatus) ? <SynonymMark /> : null}
      <SciName name={n.name} rank={n.rank} usageRank={n.usageRank} kind={n.kind} to={`/name/${n.id}`} acts={n.actTypes} />
      {n.mainSubject ? <MainSubjectMark /> : null}
      {n.placementMethod === 'VERBATIM_CONTEXT' ? <VerbatimMark /> : null}
      {isSynonym(n.usageStatus) ? <SynonymWord /> : null}
    </span>
  );
}

function NodeLabel({ node }: { node: TreeNode }) {
  if (node.names.length) {
    return <>{node.names.map((n, i) => <span key={n.id}>{i > 0 ? ', ' : null}<Found n={n} /></span>)}</>;
  }
  const t = node.taxon!;
  return (
    <span className={classes.treeTaxon}>
      {isSynonym(t.status) ? <SynonymMark /> : null}
      <SciName name={t.name} rank={t.rank} to={t.id ? `/taxon/${t.id}` : undefined} />
      {isSynonym(t.status) ? <SynonymWord /> : null}
    </span>
  );
}

/** Below the root line every taxon has its own row, one level deeper than its parent. */
function Branch({ nodes, root = false }: { nodes: TreeNode[]; root?: boolean }) {
  return (
    <ul className={classes.tree}>
      {[...nodes].sort(order).map((node) => {
        const chain = root ? chainFrom(node) : [node];
        const last = chain[chain.length - 1];
        return (
          <li key={node.key}>
            <span className={classes.treeRow}>
              {chain.map((c, i) => (
                <span key={c.key}>{i > 0 ? <span className={classes.treeTaxon} aria-hidden> › </span> : null}<NodeLabel node={c} /></span>
              ))}
            </span>
            {last.children.length ? <Branch nodes={last.children} /> : null}
          </li>
        );
      })}
    </ul>
  );
}

/** The work's placed names in one COL tree: the shared root on one line, then every taxon on its own row, indented. */
export function NameTree({ names }: { names: NameDetail[] }) {
  const root = buildNameTree(names);
  if (!root.children.length) return null;
  return (
    <div data-testid="name-tree">
      <Branch nodes={root.children} root />
      <MarkLegend names={names} />
    </div>
  );
}
