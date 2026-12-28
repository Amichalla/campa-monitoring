import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MasterApi } from './master.api';

describe('MasterApi', () => {
  let api: MasterApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(MasterApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('caches circles per state', async () => {
    const a = api.circles(34);
    const b = api.circles(34);
    http.expectOne('/api/master/circles?stateId=34').flush([{ circleId: 1, stateId: 34, name: 'Garhwal' }]);
    expect((await a)[0].name).toBe('Garhwal');
    expect(await b).toBe(await a);
  });

  it('omits an empty circle filter for divisions', async () => {
    const p = api.divisions(34, null);
    http.expectOne('/api/master/divisions?stateId=34').flush([]);
    expect(await p).toEqual([]);
  });

  it('passes activity filters as query params', async () => {
    const p = api.activities({ subActivityId: 16, workTypeId: 1, q: '' });
    http.expectOne('/api/master/activities?subActivityId=16&workTypeId=1').flush([]);
    await p;
  });

  it('binds activities to a log frame', async () => {
    const p = api.bind([1, 2], 7);
    const req = http.expectOne('/api/master/activities/logframe');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ activityIds: [1, 2], logframeId: 7 });
    req.flush([]);
    await p;
  });
});
