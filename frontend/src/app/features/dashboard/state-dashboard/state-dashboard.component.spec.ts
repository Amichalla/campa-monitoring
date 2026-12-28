import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { StateDashboardComponent, reportPending } from './state-dashboard.component';

describe('StateDashboardComponent', () => {
  it('flags uploaded reports as pending', () => {
    expect(reportPending({ status: 'UPLOADED' } as any)).toBe(true);
    expect(reportPending({ status: 'APPROVED' } as any)).toBe(false);
    expect(reportPending(null)).toBe(false);
  });

  it('renders packages with View / Update when review is possible', async () => {
    TestBed.configureTestingModule({
      imports: [StateDashboardComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const f = TestBed.createComponent(StateDashboardComponent);
    const http = TestBed.inject(HttpTestingController);
    f.detectChanges();
    http.expectOne('/api/dashboard/state').flush({
      stateName: 'LADAKH', stats: [], pendingReviews: 1,
      packages: [{ id: 3, packageNo: 1, packageLabel: 'Package 1 (P1)', cycle: '2025-2026', status: 'MID_TERM_UPLOADED', statusLabel: 'Mid-term uploaded', actions: ['REVIEW'], midTerm: { version: 1, status: 'UPLOADED' } }],
    });
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
    const text = f.nativeElement.textContent;
    expect(text).toContain('View / Update');
    expect(f.nativeElement.querySelector('a.red')).toBeTruthy();
  });
});
