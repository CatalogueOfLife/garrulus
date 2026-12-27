import { Anchor, Text, TextInput } from '@mantine/core';
import { screen } from '@testing-library/react';
import { renderApp } from './test/render';
import classes from './theme.module.css';

describe('the interface face of Mantine texts', () => {
  it('sets hints and field labels in it, and leaves a link in the face of its sentence', () => {
    renderApp(
      <>
        <Text size="sm">A hint</Text>
        <p>A sentence with <Anchor href="/about">a link</Anchor></p>
        <TextInput label="Title" description="A description" />
      </>, '/');
    expect(screen.getByText('A hint')).toHaveClass(classes.ui);
    expect(screen.getByText('Title')).toHaveClass(classes.ui);
    expect(screen.getByText('A description')).toHaveClass(classes.hint);
    // an Anchor is a Text inside Mantine; theme.ts tells it by its static selector
    expect(screen.getByRole('link', { name: 'a link' })).not.toHaveClass(classes.ui);
  });
});
