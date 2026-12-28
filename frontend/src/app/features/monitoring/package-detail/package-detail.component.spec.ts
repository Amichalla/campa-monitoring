import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { PackageDetailComponent } from './package-detail.component';
import { DialogService } from '../../../core/services/dialog.service';
import { INITIATION_WARNING } from '../../../core/models/monitoring.models';

const detail = (status: string, actions: string[]) => ({
  pkg: {
    id: 7, stateName: 'LADAKH', packageNo: 1, cycle: '2025-2026', status, statusLabel: status, siteCount: 3, divisionCount: 1,
    completed: 1, unableToVisit: 1, pending: 1, locationsRevealed: status !== 'NOT_INITIATED', readOnly: false, actions,
  },
  sites: [],
  reports: [],
  events: [],
});

const flush = () => new Promise((r) => setTimeout(r, 0));

describe('PackageDetailComponent', () => {
  function setup(body: object) {
    TestBed.configureTestingModule({
      imports: [PackageDetailComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const f = TestBed.createComponent(PackageDetailComponent);
    const http = TestBed.inject(HttpTestingController);
    f.componentRef.setInput('id', '7');
    f.detectChanges();
    http.expectOne('/api/monitoring/packages/7').flush(body);
    return { f, http };
  }

  it('shows the exact BRD warning before initiation', async () => {
    const { f, http } = setup(detail('NOT_INITIATED', ['INITIATE']));
    await f.whenStable();
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Initiate Process');

    const dialog = TestBed.inject(DialogService);
    let seen = '';
    dialog.confirm = async (o) => {
      seen = typeof o === 'string' ? o : o.message ?? '';
      return true;
    };
    const p = f.componentInstance.initiate();
    await flush();
    const req = http.expectOne('/api/monitoring/packages/7/initiate');
    expect(req.request.body).toEqual({ confirmed: true });
    req.flush(detail('INITIATED', ['FIELD_WORK']).pkg);
    await flush();
    http.expectOne('/api/monitoring/packages/7').flush(detail('INITIATED', ['FIELD_WORK']));
    await p;
    expect(seen).toBe(INITIATION_WARNING);
    expect(f.componentInstance.pkg()!.status).toBe('INITIATED');
  });

  it('distributes unassigned works and reloads', async () => {
    const body = { ...detail('INITIATED', ['FIELD_WORK', 'DISTRIBUTE']), sites: [{ id: 1, workId: 9, status: 'NOT_STARTED' }] };
    const { f, http } = setup(body);
    await f.whenStable();
    expect(f.componentInstance.unassigned()).toBe(1);
    const p = f.componentInstance.distribute();
    await flush();
    const req = http.expectOne('/api/monitoring/packages/7/distribute');
    expect(req.request.method).toBe('POST');
    req.flush(body.pkg);
    await flush();
    http.expectOne('/api/monitoring/packages/7').flush({ ...body, sites: [{ id: 1, workId: 9, status: 'NOT_STARTED', assignedToId: 5, assignedToName: 'GW' }] });
    await p;
    expect(f.componentInstance.unassigned()).toBe(0);
  });

  it('requires reason and evidence for Unable to Visit', async () => {
    const { f } = setup(detail('IN_PROGRESS', ['FIELD_WORK', 'SUBMIT']));
    await f.whenStable();
    const c = f.componentInstance;
    c.unableReason = 'Road washed away by landslide';
    expect(c.unableValid()).toBe(false);
    c.unableFiles.set([{ id: 1, name: 'photo.jpg' }]);
    expect(c.unableValid()).toBe(true);
  });
});
