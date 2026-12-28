import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { DashboardTopComponent } from './dashboard-top.component';

describe('DashboardTopComponent', () => {
  it('formats the stat cards', () => {
    TestBed.configureTestingModule({ imports: [DashboardTopComponent], providers: [provideRouter([])] });
    const f = TestBed.createComponent(DashboardTopComponent);
    f.componentRef.setInput('stats', [{ key: 'funds', label: 'Funds', value: 1875, format: 'inr-lakh', icon: 'rupee' }]);
    f.detectChanges();
    expect(f.componentInstance.cards()[0].display).toBe('\u20b9 18.75 Cr.');
    expect(f.nativeElement.textContent).toContain('Funds');
  });

  it('shows skeletons while loading', () => {
    TestBed.configureTestingModule({ imports: [DashboardTopComponent], providers: [provideRouter([])] });
    const f = TestBed.createComponent(DashboardTopComponent);
    f.detectChanges();
    expect(f.nativeElement.querySelectorAll('app-ui-stat-card').length).toBe(6);
  });
});
