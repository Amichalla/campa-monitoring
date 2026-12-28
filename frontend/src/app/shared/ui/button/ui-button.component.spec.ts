import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { UiButtonComponent } from './ui-button.component';

@Component({
  imports: [UiButtonComponent],
  template: `<button app-ui-button variant="primary" icon="login" [loading]="busy()" (click)="clicks = clicks + 1">Login</button>`,
})
class HostComponent {
  busy = signal(false);
  clicks = 0;
}

describe('UiButtonComponent', () => {
  it('applies variant class and disables itself while loading', () => {
    TestBed.configureTestingModule({ imports: [HostComponent] });
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    const btn: HTMLButtonElement = f.nativeElement.querySelector('button');
    expect(btn.classList).toContain('primary');
    btn.click();
    expect(f.componentInstance.clicks).toBe(1);
    f.componentInstance.busy.set(true);
    f.detectChanges();
    expect(btn.disabled).toBe(true);
    expect(btn.querySelector('.spin')).toBeTruthy();
  });
});
