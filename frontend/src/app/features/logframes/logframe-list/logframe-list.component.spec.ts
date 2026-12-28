import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { LogframeListComponent } from './logframe-list.component';

describe('LogframeListComponent', () => {
  it('lists and filters log frames', async () => {
    TestBed.configureTestingModule({
      imports: [LogframeListComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const f = TestBed.createComponent(LogframeListComponent);
    f.detectChanges();
    const base = { status: 'DRAFT', version: 1, dirty: false, sectionCount: 1, indicatorCount: 2, fieldCount: 3 };
    TestBed.inject(HttpTestingController).expectOne('/api/logframes').flush([
      { ...base, id: 1, code: 'LF-01', name: 'Afforestation', category: 'Plantation' },
      { ...base, id: 2, code: 'LF-02', name: 'Check dams', category: 'Soil & Moisture' },
    ]);
    await f.whenStable();
    f.detectChanges();
    expect(f.nativeElement.querySelectorAll('.lf').length).toBe(2);
    f.componentInstance.q.set('dam');
    expect(f.componentInstance.filtered().map((r) => r.id)).toEqual([2]);
  });
});
