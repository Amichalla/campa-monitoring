import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { UiMultiselectComponent } from './ui-multiselect.component';

@Component({
  imports: [UiMultiselectComponent, FormsModule],
  template: `<app-ui-multiselect label="Divisions" [options]="opts" [(ngModel)]="val" />`,
})
class HostComponent {
  opts = ['Haridwar', 'Nainital', 'Dehradun'];
  val: string[] = ['Nainital'];
}

describe('UiMultiselectComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [HostComponent] }));

  async function setup() {
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  it('shows chips for the bound selection', async () => {
    const f = await setup();
    expect(f.nativeElement.querySelectorAll('.chip').length).toBe(1);
    expect(f.nativeElement.textContent).toContain('Nainital');
  });

  it('toggles options and supports select all', async () => {
    const f = await setup();
    f.nativeElement.querySelector('button.trigger').click();
    f.detectChanges();
    const boxes: HTMLInputElement[] = Array.from(f.nativeElement.querySelectorAll('.list input[type=checkbox]'));
    boxes[0].click();
    expect(f.componentInstance.val).toEqual(['Nainital', 'Haridwar']);
    f.nativeElement.querySelector('.opt.all input').click();
    expect(f.componentInstance.val.sort()).toEqual(['Dehradun', 'Haridwar', 'Nainital']);
  });

  it('filters options by search text', async () => {
    const f = await setup();
    f.nativeElement.querySelector('button.trigger').click();
    f.detectChanges();
    const s: HTMLInputElement = f.nativeElement.querySelector('.search input');
    s.value = 'dun';
    s.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(f.nativeElement.querySelectorAll('.list .opt').length).toBe(1);
  });
});
