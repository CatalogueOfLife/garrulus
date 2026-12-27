import { Burger, Group, Menu, type MenuProps } from '@mantine/core';
import { useDisclosure } from '@mantine/hooks';
import { NavLink, useLocation } from 'react-router-dom';
import { useMe } from '../auth/useMe';

export const SITE_LINKS = [
  { to: '/', label: 'Search' },
  { to: '/journals', label: 'Journals' },
  { to: '/about', label: 'About' },
];

// the current place in the burger's menu: underlined in red, like every chosen item
const current = { textDecorationLine: 'underline', textDecorationColor: 'var(--gr-red)', textDecorationThickness: '2px', textUnderlineOffset: '4px' };

const isActive = (to: string, path: string) => (to === '/' ? path === '/' : path === to || path.startsWith(`${to}/`));

/** The three site links: inline from the sm breakpoint up, the current one in red type; a burger menu below. */
export function SiteMenu({ menuPosition = 'bottom-start' }: {
  /** Where the burger's menu opens: bottom-end when the burger stands at the right edge. */
  menuPosition?: MenuProps['position'];
} = {}) {
  const [opened, { toggle, close }] = useDisclosure(false);
  const { pathname } = useLocation();
  const me = useMe();
  const links = me.data?.admin ? [...SITE_LINKS, { to: '/admin', label: 'Admin' }] : SITE_LINKS;
  return (
    <>
      <Group component="nav" aria-label="Site" gap={28} visibleFrom="sm" wrap="nowrap">
        {links.map((l) => (
          <NavLink key={l.to} to={l.to} end={l.to === '/'}
            style={({ isActive: a }) => ({ color: a ? 'var(--gr-red)' : 'inherit', textDecorationLine: 'none' })}>
            {l.label}
          </NavLink>
        ))}
      </Group>
      <Menu opened={opened} onChange={(o) => (o ? toggle() : close())} position={menuPosition}>
        <Menu.Target>
          <Burger opened={opened} onClick={toggle} size="sm" ml="sm" hiddenFrom="sm" aria-label="Menu" />
        </Menu.Target>
        <Menu.Dropdown>
          {links.map((l) => (
            <Menu.Item key={l.to} component={NavLink} to={l.to} onClick={close}
              data-active={isActive(l.to, pathname) || undefined}
              style={isActive(l.to, pathname) ? current : undefined}>
              {l.label}
            </Menu.Item>
          ))}
        </Menu.Dropdown>
      </Menu>
    </>
  );
}
