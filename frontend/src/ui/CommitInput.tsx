import { useEffect, useState } from 'react';
import { TextInput } from '@mantine/core';

/**
 * A text input for a filter: it keeps its own state while typing and commits the trimmed text on Enter or on leaving it,
 * and only when it changed, so that a click elsewhere never goes back to the first page. It follows its value (Back, a link).
 */
export function CommitInput({ label, value, onCommit, clean = (v) => v, normal = (v) => v, ...input }: {
  label: string;
  value: string;
  onCommit: (v: string) => void;
  /** Applied to what is typed: digits only, upper case. */
  clean?: (v: string) => string;
  /** The value that is committed, and then shown, for a text: a number within its limits, '' for one that is none. */
  normal?: (v: string) => string;
  inputMode?: 'numeric' | 'decimal';
  placeholder?: string;
  title?: string;
  maxLength?: number;
  w?: number;
}) {
  const [local, setLocal] = useState(value);
  useEffect(() => setLocal(value), [value]);
  const commit = () => {
    const v = normal(local.trim());
    if (v !== local.trim()) setLocal(v);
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
