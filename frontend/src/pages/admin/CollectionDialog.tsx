import { useState } from 'react';
import { Alert, Button, Group, Modal, Textarea, TextInput } from '@mantine/core';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { ApiError, createAdminCollection, patchAdminCollection, type AdminCollection } from '../../api';
import { errMessage } from './adminUi';

/**
 * Creates a curated collection (slug, title, description, homepage; the slug is final) or edits one (title, description
 * and homepage). A DOMAIN collection has no homepage: only its title and description are edited, which the nightly
 * rebuild then keeps.
 */
export function CollectionDialog({ collection, onClose }: { collection?: AdminCollection | null; onClose: () => void }) {
  const client = useQueryClient();
  const editing = collection != null;
  const domain = collection?.kind === 'DOMAIN';
  const [slug, setSlug] = useState('');
  const [title, setTitle] = useState(collection?.title ?? '');
  const [description, setDescription] = useState(collection?.description ?? '');
  const [homepage, setHomepage] = useState(collection?.homepage ?? '');
  const [problem, setProblem] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: () => {
      const text = (v: string) => (v.trim() === '' ? null : v.trim());
      if (collection) {
        return patchAdminCollection(collection.slug, domain
          ? { title: title.trim(), description: text(description) }
          : { title: title.trim(), description: text(description), homepage: text(homepage) });
      }
      return createAdminCollection({ slug: slug.trim(), title: title.trim(), description: text(description), homepage: text(homepage) });
    },
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['admin', 'collections'] });
      client.invalidateQueries({ queryKey: ['admin', 'collection'] });
      onClose();
    },
    onError: (e) => setProblem(e instanceof ApiError && e.status === 409 ? 'This slug is taken: another collection has it.'
      : e instanceof ApiError && e.status === 400
        ? 'The server refused this input: the slug is lower-case letters and digits joined by single hyphens (at most 40), the homepage an http(s) address.'
        : errMessage(e)),
  });
  const ready = title.trim() !== '' && (editing || slug.trim() !== '');
  return (
    <Modal opened onClose={onClose} title={editing ? `Edit ${collection.title}` : 'New collection'}>
      {!editing && (
        <TextInput label="Slug" description="The collection's address in the API, e.g. zobodat. It cannot be changed later." value={slug}
          onChange={(e) => setSlug(e.target.value)} maxLength={40} mb="sm" />
      )}
      <TextInput label="Title" value={title} onChange={(e) => setTitle(e.target.value)} maxLength={500} mb="sm" />
      <Textarea label="Description" description="Public, a short text." value={description} onChange={(e) => setDescription(e.target.value)}
        autosize minRows={2} maxLength={2000} mb="sm" />
      {!domain && <TextInput label="Homepage" placeholder="https://…" value={homepage} onChange={(e) => setHomepage(e.target.value)} maxLength={2000} mb="sm" />}
      {domain && <p>The journals of a website collection follow their websites, so they are not edited by hand. Title and description stay through the nightly rebuild.</p>}
      {problem && <Alert color="red" mb="sm">{problem}</Alert>}
      <Group>
        <Button loading={save.isPending} disabled={!ready} onClick={() => { setProblem(null); save.mutate(); }}>{editing ? 'Save' : 'Create'}</Button>
        <Button variant="subtle" onClick={onClose}>Cancel</Button>
      </Group>
    </Modal>
  );
}
