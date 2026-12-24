import { useEffect, useRef, useState } from 'react';
import { CloseButton, Combobox, Group, Loader, Stack, Text, TextInput, useCombobox } from '@mantine/core';
import { useDebouncedValue } from '@mantine/hooks';
import { useQuery } from '@tanstack/react-query';
import { getXr, suggestTaxa } from '../api';
import { isItalicName, isNameMarker } from '../ui/nameStyle';
import { NameText } from '../ui/SciName';
import styles from '../ui/pages.module.css';

interface Props {
  /** The label of the selected taxon, if any. */
  label?: string;
  onPick: (usageId: string, label: string) => void;
  onClear: () => void;
}

/** A word of the name in a suggestion: an epithet, a subgenus in brackets, a hybrid sign or a rank marker. */
const isNameWord = (words: string[], i: number) =>
  /^×?[a-z-]+$/.test(words[i]) || /^\([A-Z][a-z-]+\)$/.test(words[i]) || isNameMarker(words, i);

/** A suggestion with only its name italic: genus (and epithets) of a genus-or-below rank, the rest, authorship included, roman. */
export function SuggestionName({ text, rank }: { text: string; rank?: string }) {
  const words = text.split(' ');
  if (!isItalicName(text, { rank }) && rank) return <>{text}</>;
  let end = 1;
  while (end < words.length && isNameWord(words, end)) end++;
  // a trailing marker is not part of the name
  while (end > 1 && isNameMarker(words.slice(0, end), end - 1)) end--;
  if (!/^×?[A-Z]/.test(words[0]) || (!rank && end === 1)) return <>{text}</>;
  const rest = words.slice(end).join(' ');
  return <><NameText text={words.slice(0, end).join(' ')} italic />{rest ? ` ${rest}` : ''}</>;
}

export function TaxonPicker({ label, onPick, onClear }: Props) {
  const [text, setText] = useState('');
  const input = useRef<HTMLInputElement>(null);
  const [debounced] = useDebouncedValue(text.trim(), 200);
  const xr = useQuery({ queryKey: ['xr'], queryFn: getXr, staleTime: Infinity });
  const xrKey = xr.data?.key;
  const suggest = useQuery({
    queryKey: ['suggest', xrKey, debounced],
    queryFn: ({ signal }) => suggestTaxa(xrKey!, debounced, signal),
    enabled: xrKey !== undefined && debounced.length >= 2,
  });
  const options = text.trim().length >= 2 ? suggest.data?.slice(0, 8) ?? [] : [];
  const none = text.trim().length >= 2 && suggest.data?.length === 0;
  const combobox = useCombobox();
  // other suggestions, none of them chosen yet: Enter never takes the one that happens to stand in the old place
  const { resetSelectedOption } = combobox;
  useEffect(() => resetSelectedOption(), [suggest.data, resetSelectedOption]);

  return (
    <Stack gap={4}>
      {label ? (
        <Group gap={4} wrap="nowrap">
          <Text size="sm">{label}</Text>
          <CloseButton size="sm" aria-label="Clear taxon" onClick={() => { onClear(); input.current?.focus(); }} />
        </Group>
      ) : null}
      <Combobox store={combobox} onOptionSubmit={(id) => {
        const s = options.find((o) => o.usageId === id);
        if (!s) return;
        onPick(s.usageId, s.match);
        setText('');
        combobox.closeDropdown();
      }}>
        <Combobox.Target withExpandedAttribute>
          <TextInput
            ref={input}
            role="combobox"
            aria-autocomplete="list"
            aria-label="Taxon"
            placeholder="Find a taxon…"
            value={text}
            onChange={(e) => { setText(e.currentTarget.value); combobox.openDropdown(); }}
            onFocus={() => combobox.openDropdown()}
            onBlur={() => combobox.closeDropdown()}
            rightSection={suggest.isFetching ? <Loader size="xs" /> : null}
            disabled={xr.isError}
            description={xr.isError ? 'The taxon search is unavailable.' : undefined}
          />
        </Combobox.Target>
        <Combobox.Dropdown hidden={!options.length}>
          <Combobox.Options aria-label="Taxon suggestions">
            {options.map((s) => (
              <Combobox.Option key={s.usageId} value={s.usageId}><SuggestionName text={s.suggestion} rank={s.rank} /></Combobox.Option>
            ))}
          </Combobox.Options>
        </Combobox.Dropdown>
      </Combobox>
      <Text size="sm" role="status">{none ? 'No taxon found.' : null}</Text>
      {suggest.isError ? <p className={styles.error}>Suggestions failed.</p> : null}
    </Stack>
  );
}
