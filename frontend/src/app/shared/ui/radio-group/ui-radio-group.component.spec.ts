import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { UiRadioGroupComponent } from './ui-radio-group.component';

@Component({
  imports: [UiRadioGroupComponent, FormsModule],
  template: `<app-ui-radio-group label="Report" [options]="opts" [(ngModel)]="val" />`,
})
class HostComponent {
  opts = [{ label: 'Mid-term', value: 'MID_TERM' }, { label: 'Final', value: 'FINAL' }];
  val = 'MID_TERM';
}

describe('UiRadioGroupComponent', () => {
  it('marks the bound option and updates on pick', async () => {
    TestBed.configureTestingModule({ imports: [HostComponent] });
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    const labels = f.nativeElement.querySelectorAll('label.opt');
    expect(labels[0].classList).toContain('on');
    (labels[1].querySelector('input') as HTMLInputElement).click();
    expect(f.componentInstance.val).toBe('FINAL');
  });
});
