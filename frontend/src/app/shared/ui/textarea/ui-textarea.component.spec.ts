import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { UiTextareaComponent } from './ui-textarea.component';

@Component({
  imports: [UiTextareaComponent, FormsModule],
  template: `<app-ui-textarea label="Remarks" [maxlength]="20" [(ngModel)]="val" />`,
})
class HostComponent {
  val = 'hello';
}

describe('UiTextareaComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [HostComponent] }));

  it('binds value both ways and shows a character counter', async () => {
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    const ta: HTMLTextAreaElement = f.nativeElement.querySelector('textarea');
    expect(ta.value).toBe('hello');
    expect(f.nativeElement.querySelector('.count').textContent).toContain('5/20');
    ta.value = 'hello world';
    ta.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(f.componentInstance.val).toBe('hello world');
    expect(f.nativeElement.querySelector('.count').textContent).toContain('11/20');
  });
});
