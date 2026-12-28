import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { UiPanelComponent } from './ui-panel.component';

@Component({
  imports: [UiPanelComponent],
  template: `<app-ui-panel heading="Resources" icon="file-text"><button panelActions>Export</button><p class="b">Body</p></app-ui-panel>`,
})
class HostComponent {}

describe('UiPanelComponent', () => {
  it('renders title, projected actions and body', () => {
    TestBed.configureTestingModule({ imports: [HostComponent] });
    const f = TestBed.createComponent(HostComponent);
    f.detectChanges();
    const el: HTMLElement = f.nativeElement;
    expect(el.querySelector('h3')?.textContent).toBe('Resources');
    expect(el.querySelector('.acts button')?.textContent).toBe('Export');
    expect(el.querySelector('.body .b')).toBeTruthy();
  });
});
