import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { UiInputComponent } from './ui-input.component';

@Component({
  imports: [UiInputComponent, ReactiveFormsModule],
  template: `<app-ui-input label="Username" [formControl]="ctl" type="password" />`,
})
class HostComponent {
  ctl = new FormControl<string | null>('abc', Validators.required);
}

describe('UiInputComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [HostComponent] }));

  it('writes the form value into the native input', async () => {
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    await f.whenStable();
    const el: HTMLInputElement = f.nativeElement.querySelector('input');
    expect(el.value).toBe('abc');
    expect(f.nativeElement.querySelector('.req')).toBeTruthy();
  });

  it('propagates typing to the form control and shows required error', () => {
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    const el: HTMLInputElement = f.nativeElement.querySelector('input');
    el.value = '';
    el.dispatchEvent(new Event('input'));
    el.dispatchEvent(new Event('blur'));
    f.detectChanges();
    expect(f.componentInstance.ctl.value).toBe('');
    expect(f.nativeElement.querySelector('.ui-error')?.textContent).toContain('Username is required');
  });

  it('toggles password visibility', () => {
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    const el: HTMLInputElement = f.nativeElement.querySelector('input');
    expect(el.type).toBe('password');
    f.nativeElement.querySelector('button.eye').click();
    f.detectChanges();
    expect(el.type).toBe('text');
  });
});
