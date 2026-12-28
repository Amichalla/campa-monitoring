import { TestBed } from '@angular/core/testing';
import { SelectPopupService } from './select-popup.service';

describe('SelectPopupService', () => {
  let svc: SelectPopupService;
  let sel: HTMLSelectElement;

  // One instance for the whole suite: every init() registers document listeners, as the single app instance does.
  beforeAll(() => {
    svc = TestBed.inject(SelectPopupService);
    svc.init();
  });

  beforeEach(() => {
    sel = document.createElement('select');
    ['All', 'A very long activity head name that would overflow the screen', 'Short'].forEach((t, i) => {
      const o = document.createElement('option');
      o.value = String(i);
      o.text = t;
      sel.appendChild(o);
    });
    document.body.appendChild(sel);
  });

  afterEach(() => {
    svc.close();
    sel.remove();
  });

  const press = () => sel.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true, button: 0 }));

  it('opens a popup listing every option and marks the selected one', () => {
    press();
    const opts = document.querySelectorAll('.sel-pop .sel-pop-opt');
    expect(opts.length).toBe(3);
    expect(opts[0].classList).toContain('sel');
  });

  it('picking an option updates the select and fires change', () => {
    let changed = '';
    sel.addEventListener('change', () => (changed = sel.value));
    press();
    (document.querySelectorAll('.sel-pop .sel-pop-opt')[2] as HTMLElement).click();
    expect(changed).toBe('2');
    expect(document.querySelector('.sel-pop')).toBeNull();
  });

  it('keeps the popup inside the viewport', () => {
    sel.style.cssText = `position:fixed;left:${window.innerWidth - 40}px;top:10px;width:30px`;
    press();
    const r = document.querySelector('.sel-pop')!.getBoundingClientRect();
    expect(r.right).toBeLessThanOrEqual(window.innerWidth);
    expect(r.left).toBeGreaterThanOrEqual(0);
  });

  it('leaves data-native selects alone', () => {
    sel.setAttribute('data-native', '');
    press();
    expect(document.querySelector('.sel-pop')).toBeNull();
  });
});
