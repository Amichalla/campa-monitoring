import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { UiToggleComponent } from './ui-toggle.component';

@Component({
  imports: [UiToggleComponent, FormsModule],
  template: `<app-ui-toggle label="Published" [(ngModel)]="on" />`,
})
class HostComponent {
  on = false;
}

describe('UiToggleComponent', () => {
  it('flips the bound value and reflects aria-checked', async () => {
    TestBed.configureTestingModule({ imports: [HostComponent] });
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    await f.whenStable();
    const btn: HTMLButtonElement = f.nativeElement.querySelector('button');
    btn.click();
    f.detectChanges();
    expect(f.componentInstance.on).toBe(true);
    expect(btn.getAttribute('aria-checked')).toBe('true');
  });
});
