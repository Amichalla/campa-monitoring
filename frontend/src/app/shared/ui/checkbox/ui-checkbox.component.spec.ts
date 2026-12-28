import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { UiCheckboxComponent } from './ui-checkbox.component';

@Component({
  imports: [UiCheckboxComponent, FormsModule],
  template: `<app-ui-checkbox [(ngModel)]="ok">I accept</app-ui-checkbox>`,
})
class HostComponent {
  ok = false;
}

describe('UiCheckboxComponent', () => {
  it('toggles the bound boolean and projects its label', async () => {
    TestBed.configureTestingModule({ imports: [HostComponent] });
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    await f.whenStable();
    expect(f.nativeElement.textContent).toContain('I accept');
    f.nativeElement.querySelector('input').click();
    expect(f.componentInstance.ok).toBe(true);
  });
});
