import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { ApprovedReportsComponent } from './approved-reports.component';

describe('ApprovedReportsComponent', () => {
  it('loads and filters by report type', async () => {
    TestBed.configureTestingModule({
      imports: [ApprovedReportsComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const f = TestBed.createComponent(ApprovedReportsComponent);
    f.detectChanges();
    const base = { packageId: 1, version: 1, attachmentId: 5, fileName: 'r.pdf', sizeBytes: 10, status: 'APPROVED', uploadedByName: 'X', uploadedAt: '2026-01-01', stateName: 'GOA', cycle: '2025-2026' };
    TestBed.inject(HttpTestingController).expectOne('/api/monitoring/reports/approved').flush([
      { ...base, id: 1, type: 'MID_TERM', typeLabel: 'Mid-term' },
      { ...base, id: 2, type: 'FINAL', typeLabel: 'Final' },
    ]);
    await f.whenStable();
    f.componentInstance.type.set('FINAL');
    expect(f.componentInstance.filtered().map((r) => r.id)).toEqual([2]);
  });
});
