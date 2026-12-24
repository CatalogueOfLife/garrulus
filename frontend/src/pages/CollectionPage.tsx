import { Alert, Loader, Pagination, Text } from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { getCollection, listSources } from '../api';
import { FollowActions } from '../components/FollowActions';
import { homepageHost } from '../components/HomepageLink';
import { JournalRow } from '../components/JournalRow';
import { Section } from '../components/Section';
import { TaxonTreeFacet } from '../components/TaxonTreeFacet';
import { DetailHead } from '../ui/DetailHead';
import { EmptyState } from '../ui/EmptyState';
import { NotFound, isNotFound, loadFailed, retryUnlessNotFound } from '../ui/NotFound';
import classes from '../ui/detail.module.css';
import styles from '../ui/pages.module.css';
import { usePageTitle } from '../usePageTitle';

const LIMIT = 50;

/** A collection of journals: what it is, its papers, its feed and follow, and its public journals. */
export function CollectionPage() {
  const { slug = '' } = useParams();
  const [params, setParams] = useSearchParams();
  const page = Math.max(1, Number(params.get('page')) || 1);
  // the taxon opened in the collection's taxon tree
  const taxon = params.get('taxon') || undefined;
  const collection = useQuery({ queryKey: ['collection', slug], queryFn: () => getCollection(slug), retry: retryUnlessNotFound });
  const journals = useQuery({
    queryKey: ['collection-journals', slug, page],
    queryFn: () => listSources({ collection: slug, limit: LIMIT, offset: (page - 1) * LIMIT }),
    enabled: collection.isSuccess,
    placeholderData: (prev) => prev,
  });
  const c = collection.data;
  usePageTitle(c?.title ?? 'Collection');

  if (loadFailed(collection)) {
    return isNotFound(collection.error)
      ? <NotFound title="Collection not found">There is no collection at this address.</NotFound>
      : <Alert color="red">{(collection.error as Error).message}</Alert>;
  }
  if (!c) return <Loader size="sm" />;
  const host = homepageHost(c.homepage);
  const pages = journals.data ? Math.ceil(journals.data.total / LIMIT) : 0;

  return (
    <article>
      <DetailHead
        title={c.title}
        parts={[
          c.kind === 'DOMAIN' ? 'Journals of one website' : null,
          host && c.homepage && (
            <a href={c.homepage} target="_blank" rel="noopener noreferrer nofollow" title={c.homepage}>
              {host}<span aria-hidden="true"> ↗</span>
            </a>
          ),
        ]}
        actions={<FollowActions type="COLLECTION" target={c.slug} label={c.title} feed={`/feeds/collection/${encodeURIComponent(c.slug)}.atom`} />}
      />
      {c.description ? <p>{c.description}</p> : null}
      <p className={classes.more}><Link to={`/?collection=${encodeURIComponent(c.slug)}`}>Show papers</Link></p>

      <TaxonTreeFacet collection={c.slug} focus={taxon}
        onFocus={(t) => setParams((p) => {
          const n = new URLSearchParams(p);
          if (t === undefined) n.delete('taxon'); else n.set('taxon', t);
          return n;
        })}
        note="Papers of the journals of this collection naming each taxon, all years." />

      <Section title="Journals">
        {loadFailed(journals) ? <Alert color="red">{(journals.error as Error).message}</Alert>
          : !journals.data ? <Loader size="sm" />
          : (
            <>
              <Text size="sm" c="dimmed" mb="xs">{journals.data.total} {journals.data.total === 1 ? 'journal' : 'journals'}</Text>
              {journals.data.results.length ? (
                <ul className={styles.ruled}>
                  {journals.data.results.map((s) => <JournalRow key={s.id} s={s} />)}
                </ul>
              ) : <EmptyState title="No journals yet.">This collection has no public journals.</EmptyState>}
              {pages > 1 ? <Pagination mt="lg" total={pages} value={page} onChange={(p) => setParams((old) => {
                const n = new URLSearchParams(old);
                if (p > 1) n.set('page', String(p)); else n.delete('page');
                return n;
              })} /> : null}
            </>
          )}
      </Section>
    </article>
  );
}
