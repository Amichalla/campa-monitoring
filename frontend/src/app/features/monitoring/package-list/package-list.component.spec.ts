import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { PackageListComponent, progress } from './package-list.component';

describe('PackageListComponent', () => {
  it('computes progress', () => {
    expect(progress({ siteCount: 10, completed: 4, unableToVisit: 1 })).toBe(50);
    expect(progress({ siteCount: 0, completed: 0, unableToVisit: 0 })).toBe(0);
  });

  it('filters by state', async () => {
    TestBed.configureTestingModule({
      imports: [PackageListComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const f = TestBed.createComponent(PackageListComponent);
    const http = TestBed.inject(HttpTestingController);
    f.detectChanges();
    const base = { cycle: '2025-2026', status: 'ASSIGNED', statusLabel: 'Assigned', actions: [], siteCount: 4, completed: 0, unableToVisit: 0, pending: 4 };
    http.expectOne('/api/monitoring/packages').flush([
      { ...base, id: 1, stateName: 'LADAKH', packageNo: 1, packageLabel: 'P1' },
      { ...base, id: 2, stateName: 'GOA', packageNo: 1, packageLabel: 'P1' },
    ]);
    await f.whenStable();
    f.componentInstance.state.set('GOA');
    expect(f.componentInstance.filtered().map((p) => p.id)).toEqual([2]);
  });
});
