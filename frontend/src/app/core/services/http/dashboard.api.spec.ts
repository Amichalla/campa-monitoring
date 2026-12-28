import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { DashboardApi } from './dashboard.api';

describe('DashboardApi', () => {
  it('calls the three role dashboards', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const api = TestBed.inject(DashboardApi);
    const http = TestBed.inject(HttpTestingController);
    const n = api.national();
    const s = api.state();
    const e = api.entity();
    http.expectOne('/api/dashboard/national').flush({ stats: [] });
    http.expectOne('/api/dashboard/state').flush({ stats: [] });
    http.expectOne('/api/dashboard/entity').flush({ stats: [] });
    await Promise.all([n, s, e]);
    http.verify();
  });
});
