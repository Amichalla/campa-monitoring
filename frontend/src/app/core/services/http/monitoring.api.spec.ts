import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MonitoringApi } from './monitoring.api';

describe('MonitoringApi', () => {
  let api: MonitoringApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(MonitoringApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists packages', async () => {
    const p = api.packages();
    const req = http.expectOne('/api/monitoring/packages');
    expect(req.request.method).toBe('GET');
    req.flush([{ id: 1 }]);
    expect(await p).toEqual([{ id: 1 }]);
  });

  it('initiates with the confirmation flag', async () => {
    const p = api.initiate(7);
    const req = http.expectOne('/api/monitoring/packages/7/initiate');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ confirmed: true });
    req.flush({});
    await p;
  });

  it('submits the OTP', async () => {
    const p = api.submit(3, '123456');
    const req = http.expectOne('/api/monitoring/packages/3/submit');
    expect(req.request.body).toEqual({ otp: '123456' });
    req.flush({});
    await p;
  });

  it('returns a report with remarks', async () => {
    const p = api.returnReport(9, 'Please fix');
    const req = http.expectOne('/api/monitoring/reports/9/review');
    expect(req.request.body).toEqual({ action: 'RETURN', remarks: 'Please fix' });
    req.flush({});
    await p;
  });

  it('updates a schedule with PUT', async () => {
    const p = api.updateSchedule(4, { stateId: 1, apoPackageId: 9, selectionDate: '2026-01-01', reason: 'Field visit' });
    const req = http.expectOne('/api/monitoring/schedules/4');
    expect(req.request.method).toBe('PUT');
    req.flush({});
    await p;
  });
});
