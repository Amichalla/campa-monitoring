import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AnalyticsApi } from './analytics.api';

describe('AnalyticsApi', () => {
  let api: AnalyticsApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(AnalyticsApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sends repeated activities params and skips blanks', async () => {
    const p = api.activities({ stateId: 34, finYear: '', activities: ['Watch and Ward', 'Fencing, wire'] }, 'division');
    const req = http.expectOne((r) => r.url === '/api/analytics/activities');
    expect(req.request.params.getAll('activities')).toEqual(['Watch and Ward', 'Fencing, wire']);
    expect(req.request.params.get('stateId')).toBe('34');
    expect(req.request.params.has('finYear')).toBe(false);
    expect(req.request.params.get('groupBy')).toBe('division');
    req.flush({ groupBy: 'division', rows: [] });
    expect((await p).groupBy).toBe('division');
  });

  it('pages the tracker', async () => {
    const p = api.tracker({ status: 'COMPLETE', page: 2, size: 10 });
    const req = http.expectOne((r) => r.url === '/api/analytics/work-tracker');
    expect(req.request.params.get('status')).toBe('COMPLETE');
    expect(req.request.params.get('page')).toBe('2');
    req.flush({ items: [], total: 0 });
    expect((await p).total).toBe(0);
  });
});
