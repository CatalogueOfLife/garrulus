import { useState } from 'react';
import { Alert, Button, TextInput } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useNavigate } from 'react-router-dom';
import { ApiError, createLookup, listLookups } from '../../api';
import classes from './admin.module.css';
import { errMessage } from './adminUi';

/** The reason the server gave for refusing the address (400 with `{error}`), if any. */
function refusal(e: unknown): string | undefined {
  const body = e instanceof ApiError && e.status === 400 ? e.body as { error?: unknown } | undefined : undefined;
  return typeof body?.error === 'string' ? body.error : undefined;
}

/**
 * The "Website" tab of "Add a journal": an address to the indexer's site lookup (journals it belongs to, feeds, routes),
 * then the result page; below it the recent lookups, which are kept for a week.
 */
export function LookupBox({ onClose }: { onClose: () => void }) {
  const client = useQueryClient();
  const navigate = useNavigate();
  const [url, setUrl] = useState('');
  const start = useMutation({
    mutationFn: () => createLookup(url.trim(), false),
    onSuccess: ({ id }) => { client.invalidateQueries({ queryKey: ['admin', 'lookups'] }); navigate(`/admin/lookups/${id}`); },
  });
  const recent = useQuery({ queryKey: ['admin', 'lookups'], queryFn: () => listLookups(10) });
  return (
    <div>
      <form className={classes.actions} style={{ alignItems: 'flex-end' }}
        onSubmit={(e) => { e.preventDefault(); if (url.trim()) start.mutate(); }}>
        <TextInput label="Website address" placeholder="https://…" value={url} onChange={(e) => setUrl(e.target.value)} w={420} maxLength={2000} />
        <Button type="submit" loading={start.isPending} disabled={url.trim() === ''}>Look up</Button>
        <Button variant="subtle" onClick={onClose}>Close</Button>
      </form>
      {start.isError && <Alert color="red">{refusal(start.error) ?? errMessage(start.error)}</Alert>}
      {recent.data && recent.data.length > 0 && (
        <ul className={classes.muted}>
          {recent.data.map((l) => (
            <li key={l.id}>
              <Link to={`/admin/lookups/${l.id}`}>{l.url}</Link>{' '}
              {l.state === 'DONE' ? (l.bestMatch ? `· ${l.bestMatch}` : '· no known journal') : `· ${l.state.toLowerCase()}`}{' '}
              · {new Date(l.created).toLocaleString()}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
