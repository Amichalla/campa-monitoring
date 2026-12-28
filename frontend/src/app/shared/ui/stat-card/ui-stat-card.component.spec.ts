import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { UiStatCardComponent } from './ui-stat-card.component';

describe('UiStatCardComponent', () => {
  it('formats numbers using Indian grouping', () => {
    TestBed.configureTestingModule({ imports: [UiStatCardComponent], providers: [provideRouter([])] });
    const f = TestBed.createComponent(UiStatCardComponent);
    f.componentRef.setInput('value', 1250000);
    f.componentRef.setInput('label', 'Sites');
    f.detectChanges();
    expect(f.nativeElement.querySelector('.val').textContent).toBe('12,50,000');
    expect(f.nativeElement.querySelector('.lbl').textContent).toBe('Sites');
  });

  it('renders a dash for empty values and a link when provided', () => {
    TestBed.configureTestingModule({ imports: [UiStatCardComponent], providers: [provideRouter([])] });
    const f = TestBed.createComponent(UiStatCardComponent);
    f.componentRef.setInput('link', '/packages');
    f.detectChanges();
    expect(f.nativeElement.querySelector('a.stat')).toBeTruthy();
    expect(f.nativeElement.querySelector('.val').textContent).toBe('—');
  });
});
