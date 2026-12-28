import { apoPackageLabel, emptyScheduleForm, scheduleFormError } from './schedules.component';

describe('scheduleFormError', () => {
  const valid = () => ({ ...emptyScheduleForm(), stateId: 17, cycle: '2025-2026', apoPackageId: 5, selectionDate: '2026-01-10' });

  it('accepts a complete new schedule', () => {
    expect(scheduleFormError(valid())).toBeNull();
  });

  it('requires state, year, generated package and date', () => {
    expect(scheduleFormError(emptyScheduleForm())).toContain('State');
    expect(scheduleFormError({ ...valid(), cycle: null })).toContain('financial year');
    expect(scheduleFormError({ ...valid(), apoPackageId: null })).toContain('package');
    expect(scheduleFormError({ ...valid(), selectionDate: '' })).toContain('date');
  });

  it('requires a reason when an existing date is revised', () => {
    const f = { ...valid(), id: 3, originalDate: '2026-01-01' };
    expect(scheduleFormError(f)).toContain('reason');
    expect(scheduleFormError({ ...f, reason: 'Model code of conduct' })).toBeNull();
    expect(scheduleFormError({ ...f, selectionDate: '2026-01-01' })).toBeNull();
  });
});

describe('apoPackageLabel', () => {
  it('names the package with its sampled and eligible activity counts', () => {
    const label = apoPackageLabel({
      id: 3, packageName: 'x', packageType: 'PACKAGE_2', stateId: 1, stateName: 'S', referenceFinancialYear: '2026-2027', ruleVersionId: 1,
      policyVersionId: 1, generationJobId: 7, status: 'COMPLETED', activityCount: 24, plantationCount: 20, civilOtherCount: 4,
      eligibleCount: 48, samplePercent: 50, createdAt: '2026-12-02T10:00:00Z',
    });
    expect(label).toBe('Package 2 - 24 activities (50% of 48) - job #7');
  });
});
