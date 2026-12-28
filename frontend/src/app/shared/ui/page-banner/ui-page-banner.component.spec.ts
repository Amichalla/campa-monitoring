import { TestBed } from '@angular/core/testing';
import { UiPageBannerComponent } from './ui-page-banner.component';

describe('UiPageBannerComponent', () => {
  it('renders heading and subtitle', () => {
    TestBed.configureTestingModule({ imports: [UiPageBannerComponent] });
    const f = TestBed.createComponent(UiPageBannerComponent);
    f.componentRef.setInput('heading', 'State/UT Authority Dashboard');
    f.componentRef.setInput('subtitle', 'Overview of CAMPA Monitoring & Evaluation');
    f.detectChanges();
    expect(f.nativeElement.querySelector('h1').textContent).toBe('State/UT Authority Dashboard');
    expect(f.nativeElement.querySelector('p').textContent).toContain('Overview');
  });
});
