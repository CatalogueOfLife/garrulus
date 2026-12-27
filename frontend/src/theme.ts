import {
  ActionIcon,
  Alert,
  Anchor,
  Badge,
  Button,
  Checkbox,
  CloseButton,
  Combobox,
  type CSSVariablesResolver,
  Divider,
  Input,
  Loader,
  Menu,
  Modal,
  NativeSelect,
  Pagination,
  Popover,
  Radio,
  SegmentedControl,
  Select,
  Skeleton,
  Switch,
  Text,
  TextInput,
  createTheme,
  type MantineColorsTuple,
} from '@mantine/core';
import classes from './theme.module.css';

// Mantine needs real colours in its tuples; every other colour comes from the --gr-* tokens.
const ink = Array(10).fill('#000000') as unknown as MantineColorsTuple;
const red = Array(10).fill('#D2381C') as unknown as MantineColorsTuple;

// the faces come from the type roles in tokens.css
export const theme = createTheme({
  fontFamily: 'var(--gr-font-ui)',
  headings: { fontFamily: 'var(--gr-font-head)', fontWeight: 'var(--gr-head-weight)' },
  // Mantine's size steps on the type scale (13, 14, 15, 16, 22 px), so size props stay on it
  fontSizes: {
    xs: 'var(--gr-type-small-size)',
    sm: 'var(--gr-type-meta-size)',
    md: 'var(--gr-type-ui-size)',
    lg: 'var(--gr-type-body-size)',
    xl: 'var(--gr-type-lede-size)',
  },
  primaryColor: 'ink',
  colors: { ink, red },
  defaultRadius: 0,
  focusRing: 'never',
  components: {
    Button: Button.extend({ defaultProps: { radius: 'xl', variant: 'default' }, classNames: { root: classes.button } }),
    ActionIcon: ActionIcon.extend({
      classNames: { root: classes.button },
      // filled (the default) sets its glyph in white, which is the ink in dark mode; ActionIcon has no data-variant to style
      vars: (_theme, props) => ({ root: { '--ai-color': !props.variant || props.variant === 'filled' ? 'var(--gr-paper)' : undefined } }),
    }),
    // a link in a sentence is underlined; titles of list rows opt out with underline="hover"
    Anchor: Anchor.extend({ defaultProps: { underline: 'always' }, classNames: { root: classes.anchor } }),
    CloseButton: CloseButton.extend({ classNames: { root: classes.closeButton } }),
    // labels, hints and short messages, all at 13 to 15 px; an Anchor is a Text too and keeps the face of its sentence
    Text: Text.extend({ classNames: (_theme, props) => ({ root: props.inherit || props.__staticSelector === 'Anchor' ? undefined : classes.ui }) }),
    InputWrapper: Input.Wrapper.extend({ classNames: { label: classes.ui, description: classes.hint, error: classes.hint } }),
    Input: Input.extend({ classNames: { wrapper: classes.inputWrapper, input: classes.input } }),
    Combobox: Combobox.extend({ classNames: { dropdown: classes.dropdown, option: classes.option } }),
    TextInput: TextInput.extend({ defaultProps: { radius: 'xl' } }),
    Select: Select.extend({ defaultProps: { radius: 'xl' } }),
    NativeSelect: NativeSelect.extend({ defaultProps: { radius: 'xl' } }),
    SegmentedControl: SegmentedControl.extend({
      defaultProps: { radius: 'xl' },
      classNames: {
        root: classes.segRoot, control: classes.segControl, indicator: classes.segIndicator, input: classes.segInput, label: classes.segLabel,
      },
    }),
    Pagination: Pagination.extend({
      defaultProps: { radius: 'xl' },
      classNames: { control: classes.paginationControl },
    }),
    Alert: Alert.extend({
      defaultProps: { radius: 0 },
      classNames: (_theme, props) => ({
        root: classes.alertRoot,
        title: props.color === 'red' ? `${classes.alertTitle} ${classes.alertTitleRed}` : classes.alertTitle,
      }),
    }),
    Menu: Menu.extend({
      defaultProps: { radius: 0, shadow: 'none' },
      classNames: { dropdown: classes.dropdown, item: classes.menuItem, divider: classes.menuDivider },
    }),
    Modal: Modal.extend({ defaultProps: { radius: 0, shadow: 'none' }, classNames: { content: classes.modalContent, title: classes.modalTitle, overlay: classes.modalOverlay } }),
    Popover: Popover.extend({ defaultProps: { radius: 0, shadow: 'none' }, classNames: { dropdown: classes.dropdown } }),
    Divider: Divider.extend({ classNames: { root: classes.divider, label: classes.ui } }),
    Switch: Switch.extend({ classNames: { input: classes.switchInput, track: classes.switchTrack, thumb: classes.switchThumb, label: classes.ui } }),
    Checkbox: Checkbox.extend({ classNames: { input: classes.checkboxInput, icon: classes.checkboxIcon, label: classes.ui } }),
    Radio: Radio.extend({ classNames: { radio: classes.checkboxInput, icon: classes.checkboxIcon, label: classes.ui } }),
    Loader: Loader.extend({ defaultProps: { type: 'dots', color: 'var(--gr-ink)' } }),
    Skeleton: Skeleton.extend({ classNames: { root: classes.skeleton } }),
    Badge: Badge.extend({ defaultProps: { radius: 'xl' }, classNames: { root: classes.badgeRoot } }),
  },
});

const mapped: Record<string, string> = {
  '--mantine-color-body': 'var(--gr-paper)',
  '--mantine-color-text': 'var(--gr-ink)',
  '--mantine-color-dimmed': 'var(--gr-grey)',
  '--mantine-color-default-border': 'var(--gr-ink)',
  '--mantine-color-anchor': 'var(--gr-ink)',
  '--mantine-color-error': 'var(--gr-red)',
  '--mantine-primary-color-filled': 'var(--gr-ink)',
  '--mantine-primary-color-filled-hover': 'var(--gr-ink)',
  '--mantine-primary-color-contrast': 'var(--gr-paper)',
  // the ink colour (the primary): filled buttons read ink-filled, which the tuple keeps black in dark mode too
  ...Object.fromEntries(Array.from({ length: 10 }, (_, i) => [`--mantine-color-ink-${i}`, 'var(--gr-ink)'])),
  '--mantine-color-ink-filled': 'var(--gr-ink)',
  '--mantine-color-ink-filled-hover': 'var(--gr-ink)',
  '--mantine-color-ink-light': 'transparent',
  '--mantine-color-ink-light-hover': 'transparent',
  '--mantine-color-ink-light-color': 'var(--gr-ink)',
  '--mantine-color-ink-outline': 'var(--gr-ink)',
  '--mantine-color-ink-outline-hover': 'transparent',
  '--mantine-color-ink-text': 'var(--gr-ink)',
  '--mantine-color-red-filled': 'var(--gr-red)',
  '--mantine-color-red-filled-hover': 'var(--gr-red)',
  '--mantine-color-red-light-color': 'var(--gr-red)',
  '--mantine-color-red-outline': 'var(--gr-red)',
  '--mantine-color-red-text': 'var(--gr-red)',
  // Mantine's red shades (Menu.Item color="red" reads red-6), so dark mode gets the dark red
  ...Object.fromEntries(Array.from({ length: 10 }, (_, i) => [`--mantine-color-red-${i}`, 'var(--gr-red)'])),
  // red is never a fill behind text: no tinted hover or light backgrounds
  '--mantine-color-red-light': 'transparent',
  '--mantine-color-red-light-hover': 'transparent',
  '--mantine-color-red-outline-hover': 'transparent',
  // the default (outline) variant: ink on paper, no grey hover fill (Button inverts on hover in theme.module.css)
  '--mantine-color-default': 'var(--gr-paper)',
  '--mantine-color-default-hover': 'transparent',
  '--mantine-color-default-color': 'var(--gr-ink)',
  '--mantine-color-placeholder': 'var(--gr-grey)',
  '--mantine-color-disabled': 'transparent',
  '--mantine-color-disabled-color': 'var(--gr-grey)',
  '--mantine-color-disabled-border': 'var(--gr-grey)',
  '--combobox-chevron-color': 'var(--gr-ink)',
  // a required field's asterisk is not an error
  '--input-asterisk-color': 'var(--gr-ink)',
};

// Mantine defines these per colour scheme (higher specificity than :root), so they go in light and dark;
// `variables` repeats them for scheme-independent lookups.
export const cssVariablesResolver: CSSVariablesResolver = () => ({
  variables: { ...mapped },
  // gray-5 (light) and dark-3 (dark) are Mantine's disabled and placeholder text: the token grey
  light: { ...mapped, '--mantine-color-gray-5': 'var(--gr-grey)' },
  dark: { ...mapped, '--mantine-color-dark-3': 'var(--gr-grey)' },
});
