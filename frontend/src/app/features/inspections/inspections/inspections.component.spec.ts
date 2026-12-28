import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { InspectionsComponent, applyFilters, facetOptions, toRow } from './inspections.component';

describe('InspectionsComponent', () => {
  let fixture: ComponentFixture<InspectionsComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [InspectionsComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(InspectionsComponent);
  });

  it('should create', () => {
    expect(fixture.componentInstance).toBeTruthy();
  });
});

describe('inspection facets', () => {
  const base = { id: 1, code: 'X', activityId: 1, activityName: 'AR', formId: 1, status: 'DRAFT', stateName: 'Uttarakhand', finYear: '2025-2026' } as any;
  const rows = [
    toRow({ ...base, workId: 1, activityHead: 'Rule 5(2)', majorheadName: '(b) AR', workTypeName: 'Post-plantation', workActivityName: 'Watch and Ward' }),
    toRow({ ...base, workId: 1, activityHead: 'Rule 5(2)', majorheadName: '(b) AR', workTypeName: 'Post-plantation', workActivityName: 'Fencing' }),
    toRow({ ...base, workId: 2, activityHead: 'Section 6(a)', majorheadName: 'CA', workTypeName: 'Pre-plantation', workActivityName: 'Survey' }),
    toRow({ ...base, activityName: 'Legacy' }),
  ];

  it('derives the hierarchy, falling back for whole-work and non-APO inspections', () => {
    expect(rows[0].act).toBe('Watch and Ward');
    expect(rows[3].head).toBe('Non-APO inspection');
    expect(toRow({ ...base, workId: 9 }).act).toBe('Whole work');
  });

  it('lists only values present under the other filters, with counts', () => {
    expect(facetOptions(rows, {}, 'head').map((o) => o.value)).toEqual(['Non-APO inspection', 'Rule 5(2)', 'Section 6(a)']);
    expect(facetOptions(rows, { head: 'Rule 5(2)' }, 'act')).toEqual([{ value: 'Fencing', count: 1 }, { value: 'Watch and Ward', count: 1 }]);
    expect(applyFilters(rows, { head: 'Rule 5(2)', act: 'Fencing' }).length).toBe(1);
  });
});
