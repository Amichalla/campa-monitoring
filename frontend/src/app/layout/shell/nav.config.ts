import { NATIONAL, Role, TPME } from '../../core/models/models';

export interface NavLink {
  path: string;
  label: string;
  icon: string;
  roles?: Role[];
  /** Absolute URL opened in a new tab (other portals). */
  external?: boolean;
}

export interface NavGroup {
  id: string;
  label: string;
  icon: string;
  roles?: Role[];
  /** Direct link (no dropdown). */
  path?: string;
  children?: NavLink[];
}

const FIELD_VIEWERS: Role[] = [...TPME, ...NATIONAL, 'STATE_REVIEWER', 'DFO'];
const MONITORING: Role[] = [...TPME, ...NATIONAL, 'STATE_REVIEWER'];

/** Primary navigation (sidebar): Dashboards | Monitoring | Log Frames | Reports | Administration. Labels are i18n keys. */
export const NAV_GROUPS: NavGroup[] = [
  {
    id: 'home',
    label: 'Dashboards',
    icon: 'dashboard',
    children: [
      { path: '/dashboard', label: 'Dashboard', icon: 'home' },
      { path: '/analytics', label: 'Activity Analytics', icon: 'pie', roles: [...FIELD_VIEWERS, 'CEO'] },
      { path: '/tracker', label: 'Work Completion Tracker', icon: 'list-checks', roles: [...FIELD_VIEWERS, 'CEO'] },
    ],
  },
  {
    id: 'monitoring',
    label: 'Monitoring',
    icon: 'clipboard-check',
    children: [
      { path: '/packages', label: 'Monitoring Packages', icon: 'package', roles: MONITORING },
      { path: '/assignments', label: 'Entity Assignments', icon: 'handshake', roles: [...NATIONAL, 'STATE_REVIEWER', 'FACILITATOR'] },
      { path: '/schedules', label: 'Selection Schedule', icon: 'calendar-clock', roles: [...NATIONAL, 'STATE_REVIEWER'] },
      // { path: '/works', label: 'CAMPA APO Works', icon: 'trees', roles: FIELD_VIEWERS },
      { path: '/inspections', label: 'Site Inspections', icon: 'map-pinned', roles: TPME },
      { path: '/inspections/approved', label: 'Monitored Activities', icon: 'check-circle', roles: [...NATIONAL, 'STATE_REVIEWER', 'DFO'] },
      // { path: '/kml-overlaps', label: 'KML Overlaps', icon: 'layers', roles: [...NATIONAL, 'STATE_REVIEWER', 'DFO'] },
    ],
  },
  {
    id: 'design',
    label: 'Log Frames',
    icon: 'layout-list',
    children: [
      { path: '/logframes', label: 'Log Frame Designer', icon: 'layout-list', roles: [...NATIONAL] },
      { path: '/activity-master', label: 'Activity Form Mapping', icon: 'network', roles: [...NATIONAL] },
      { path: '/apo/rules', label: 'APO Activity Rules', icon: 'filter', roles: [...NATIONAL] },
      { path: '/apo/packages', label: 'APO Package Generation', icon: 'package', roles: [...NATIONAL, 'STATE_REVIEWER'] },
      { path: '/activities', label: 'CAMPA Activities', icon: 'sprout' },
    ],
  },
  {
    id: 'reports',
    label: 'Reports',
    icon: 'file-check',
    children: [
      { path: '/reports', label: 'Approved TPM&E Reports', icon: 'file-check', roles: [...NATIONAL, 'STATE_REVIEWER'] },
      { path: '/ranking', label: 'Performance & Ranking', icon: 'trophy', roles: [...NATIONAL, 'STATE_REVIEWER', 'FACILITATOR'] },
      { path: '/performance', label: 'Inspector Scores', icon: 'trophy', roles: FIELD_VIEWERS },
    ],
  },
  {
    id: 'admin',
    label: 'Administration',
    icon: 'users',
    children: [
      { path: '/entities', label: 'Monitoring Entities', icon: 'office', roles: [...NATIONAL, 'STATE_REVIEWER'] },
      { path: '/users', label: 'Team & Users', icon: 'users', roles: ['NATIONAL_ADMIN', 'FACILITATOR', 'STATE_REVIEWER'] },
      { path: '/team-work', label: 'Team Work & Reassignment', icon: 'shuffle', roles: ['NATIONAL_ADMIN', 'FACILITATOR', 'TEAM_LEAD'] },
      { path: '/audit', label: 'Audit Trail', icon: 'history', roles: [...NATIONAL, 'STATE_REVIEWER'] },
    ],
  },
];
/** Groups and links the given role predicate can see; empty dropdowns are dropped, single-child dropdowns stay grouped. */
export function visibleNav(has: (...roles: Role[]) => boolean): NavGroup[] {
  const ok = (roles?: Role[]) => !roles || has(...roles);
  return NAV_GROUPS.filter((g) => ok(g.roles))
    .map((g) => (g.children ? { ...g, children: g.children.filter((c) => ok(c.roles)) } : g))
    .filter((g) => g.path || (g.children && g.children.length));
}

/** Longest matching link label for the page title / breadcrumb. */
export function titleFor(url: string, groups: NavGroup[] = NAV_GROUPS): string {
  const links = groups.flatMap((g) => (g.path ? [{ path: g.path, label: g.id === 'home' ? 'Dashboard' : g.label }] : g.children ?? []));
  const hit = links.filter((l) => url === l.path || url.startsWith(l.path + '/') || url.startsWith(l.path + '?'))
    .sort((a, b) => b.path.length - a.path.length)[0];
  return hit?.label ?? 'CAMPA M&E Portal';
}
