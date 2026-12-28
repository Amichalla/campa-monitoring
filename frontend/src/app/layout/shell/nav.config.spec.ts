import { Role } from '../../core/models/models';
import { titleFor, visibleNav } from './nav.config';

const as = (role: Role) => (...roles: Role[]) => roles.includes(role);

describe('nav.config', () => {
  it('shows schedules and log frame designer only to National', () => {
    const nat = visibleNav(as('NATIONAL_ADMIN')).flatMap((g) => g.children ?? []).map((c) => c.path);
    const gw = visibleNav(as('GROUND_WORKER')).flatMap((g) => g.children ?? []).map((c) => c.path);
    expect(nat).toContain('/schedules');
    expect(nat).toContain('/logframes');
    expect(gw).not.toContain('/schedules');
    expect(gw).not.toContain('/logframes');
  });

  it('drops empty groups', () => {
    const dfo = visibleNav(as('DFO')).map((g) => g.id);
    expect(dfo).not.toContain('admin');
  });

  it('resolves the longest matching title', () => {
    expect(titleFor('/packages/12')).toBe('Monitoring Packages');
    expect(titleFor('/dashboard')).toBe('Dashboard');
    expect(titleFor('/analytics')).toBe('Activity Analytics');
    expect(titleFor('/nope')).toBe('CAMPA M&E Portal');
  });
});
