import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { PortalHeaderComponent } from './portal-header.component';

describe('PortalHeaderComponent', () => {
  beforeEach(() => {
    localStorage.removeItem('ui.font');
    TestBed.configureTestingModule({ imports: [PortalHeaderComponent], providers: [provideRouter([])] });
  });

  it('renders the portal title', () => {
    const f = TestBed.createComponent(PortalHeaderComponent);
    f.detectChanges();
    expect(f.nativeElement.querySelector('h1').textContent).toContain('Monitoring & Evaluation Portal');
  });

  it('persists the text size', () => {
    const f = TestBed.createComponent(PortalHeaderComponent);
    f.detectChanges();
    f.componentInstance.setFont('lg');
    expect(document.documentElement.getAttribute('data-font')).toBe('lg');
    expect(localStorage.getItem('ui.font')).toBe('lg');
    f.componentInstance.setFont('md');
    expect(document.documentElement.hasAttribute('data-font')).toBe(false);
  });
});
