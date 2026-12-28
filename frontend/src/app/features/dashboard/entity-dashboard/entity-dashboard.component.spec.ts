import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { EntityDashboardComponent } from './entity-dashboard.component';

describe('EntityDashboardComponent', () => {
  it('lists packages and shows the initiate action', async () => {
    TestBed.configureTestingModule({
      imports: [EntityDashboardComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const f = TestBed.createComponent(EntityDashboardComponent);
    const http = TestBed.inject(HttpTestingController);
    f.detectChanges();
    http.expectOne('/api/dashboard/entity').flush({
      stats: [],
      sites: [],
      packages: [{ id: 5, stateName: 'LADAKH', packageNo: 1, cycle: '2025-2026', status: 'NOT_INITIATED', statusLabel: 'Not initiated', siteCount: 8, actions: ['INITIATE'], locationsRevealed: false }],
    });
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Initiate');
    expect(f.componentInstance.awaitingInitiation().length).toBe(1);
  });
});
