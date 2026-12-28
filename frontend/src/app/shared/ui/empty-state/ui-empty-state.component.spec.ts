import { TestBed } from '@angular/core/testing';
import { UiEmptyStateComponent } from './ui-empty-state.component';

describe('UiEmptyStateComponent', () => {
  it('shows heading and message', () => {
    TestBed.configureTestingModule({ imports: [UiEmptyStateComponent] });
    const f = TestBed.createComponent(UiEmptyStateComponent);
    f.componentRef.setInput('heading', 'No packages');
    f.componentRef.setInput('message', 'Assignments appear after random selection runs.');
    f.detectChanges();
    expect(f.nativeElement.querySelector('b').textContent).toBe('No packages');
    expect(f.nativeElement.querySelector('p').textContent).toContain('random selection');
  });
});
