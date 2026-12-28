import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { UiSelectComponent } from './ui-select.component';

@Component({
  imports: [UiSelectComponent, FormsModule],
  template: `<app-ui-select label="Package" [options]="opts" [(ngModel)]="val" />`,
})
class HostComponent {
  opts = [{ label: 'Package I', value: 1 }, { label: 'Package II', value: 2 }];
  val: number | null = 2;
}

describe('UiSelectComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [HostComponent] }));

  it('renders placeholder plus options and selects the bound value', async () => {
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    const sel: HTMLSelectElement = f.nativeElement.querySelector('select');
    expect(sel.options.length).toBe(3);
    expect(sel.selectedOptions[0].textContent?.trim()).toBe('Package II');
  });

  it('emits the typed option value (not the index) on change', async () => {
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    await f.whenStable();
    const sel: HTMLSelectElement = f.nativeElement.querySelector('select');
    sel.value = '0';
    sel.dispatchEvent(new Event('change'));
    expect(f.componentInstance.val).toBe(1);
  });
});
