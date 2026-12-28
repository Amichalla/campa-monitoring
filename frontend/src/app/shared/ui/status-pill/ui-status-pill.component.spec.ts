import { TestBed } from '@angular/core/testing';
import { UiStatusPillComponent, humanize } from './ui-status-pill.component';

describe('UiStatusPillComponent', () => {
  it('maps BRD statuses to labels and tones', () => {
    TestBed.configureTestingModule({ imports: [UiStatusPillComponent] });
    const f = TestBed.createComponent(UiStatusPillComponent);
    f.componentRef.setInput('status', 'FINAL_RETURNED');
    f.detectChanges();
    const el: HTMLElement = f.nativeElement.querySelector('.pill');
    expect(el.textContent).toBe('Final Report Returned');
    expect(el.classList).toContain('red');
  });

  it('humanizes unknown statuses', () => {
    expect(humanize('SOME_NEW_STATE')).toBe('Some New State');
  });
});
