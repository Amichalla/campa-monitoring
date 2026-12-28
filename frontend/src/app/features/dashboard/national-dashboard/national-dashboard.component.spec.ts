import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { NationalDashboardComponent, bandOf, stateCoverage } from './national-dashboard.component';
import { PackageDto } from '../../../core/models/monitoring.models';

const pkg = (o: Partial<PackageDto>): PackageDto => ({
  id: 1, stateId: 1, stateName: 'LADAKH', packageNo: 1, packageLabel: 'P1', cycle: '2025-2026', status: 'IN_PROGRESS', statusLabel: 'In progress',
  entityUserId: 2, entityName: 'E', siteCount: 10, divisionCount: 2, completed: 6, unableToVisit: 2, pending: 2, locationsRevealed: true,
  readOnly: false, actions: [], ...o,
});

describe('NationalDashboardComponent', () => {
  it('computes coverage bands per state', () => {
    const d = stateCoverage([pkg({}), pkg({ id: 2, packageNo: 2, siteCount: 10, completed: 0, unableToVisit: 0 })]);
    expect(d[0].percent).toBe(40);
    expect(d[0].band).toBe(1);
    expect(bandOf(80)).toBe(3);
  });

  it('loads the national dashboard', async () => {
    TestBed.configureTestingModule({
      imports: [NationalDashboardComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const f = TestBed.createComponent(NationalDashboardComponent);
    const http = TestBed.inject(HttpTestingController);
    f.detectChanges();
    http.expectOne('/api/dashboard/national').flush({ stats: [], states: [], approvedReports: [], packages: [pkg({})] });
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
    expect(f.componentInstance.statusRows().length).toBe(1);
    expect(f.nativeElement.textContent).toContain('LADAKH');
  });
});
