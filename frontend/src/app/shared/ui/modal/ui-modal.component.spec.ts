import { TestBed } from '@angular/core/testing';
import { UiModalComponent } from './ui-modal.component';

describe('UiModalComponent', () => {
  it('opens and emits closed on the close button', () => {
    TestBed.configureTestingModule({ imports: [UiModalComponent] });
    const f = TestBed.createComponent(UiModalComponent);
    f.componentRef.setInput('heading', 'Test');
    f.componentRef.setInput('open', true);
    f.detectChanges();
    const dlg: HTMLDialogElement = f.nativeElement.querySelector('dialog');
    expect(dlg.hasAttribute('open')).toBe(true);
    let closed = false;
    f.componentInstance.closed.subscribe(() => (closed = true));
    (f.nativeElement.querySelector('.x') as HTMLButtonElement).click();
    expect(closed).toBe(true);
  });
});
