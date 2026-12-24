import { useEffect, useState } from 'react';
import { TextInput } from '@mantine/core';

/**
 * A text input for a filter: it keeps its own state while typing and commits the trimmed text on Enter or on leaving it,
 * and only when it changed, so that a click elsewhere never goes back to the first page. It follows its value (Back, a link).
 */
export function CommitInput({ label, value, onCommit, clean = (v) => v, ...input }: {
  label: string;
  value: string;
  onCommit: (v: string) => void;
  /** Applied to what is typed: digits only, upper case. */
  clean?: (v: string) => string;
  inputMode?: 'numeric';
  placeholder?: string;
  maxLength?: number;
  w?: number;
}) {
  const [local, setLocal] = useState(value);
  useEffect(() => setLocal(value), [value]);
  const commit = () => {
    const v = local.trim();
    if (v !== value) onCommit(v);
  };
  return (
    <TextInput
      {...input}
      label={label}
      value={local}
      onChange={(e) => setLocal(clean(e.currentTarget.value))}
      onBlur={commit}
      onKeyDown={(e) => {
        if (e.key === 'Enter') commit();
      }}
    />
  );
}
