import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LogFrameApi } from './logframe.api';

describe('LogFrameApi', () => {
  let api: LogFrameApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(LogFrameApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('loads designer meta', async () => {
    const p = api.meta();
    http.expectOne('/api/logframes/meta').flush({ bands: {}, fieldTypes: [], evidence: [], categories: [] });
    expect((await p).fieldTypes).toEqual([]);
  });

  it('posts a draft preview', async () => {
    const def = { includeSiteProfile: true, includeSummary: true, datasheets: false, sections: [] };
    const p = api.previewDraft('Test', def);
    const req = http.expectOne('/api/logframes/preview');
    expect(req.request.body).toEqual({ name: 'Test', definition: def });
    req.flush({ sections: [] });
    await p;
  });

  it('publishes with optional activity', async () => {
    const p = api.publish(5);
    const req = http.expectOne('/api/logframes/5/publish');
    expect(req.request.body).toEqual({ activityId: null });
    req.flush({});
    await p;
  });
});
