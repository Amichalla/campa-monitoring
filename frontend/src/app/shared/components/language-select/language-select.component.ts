import { Component, ElementRef, HostListener, inject, signal } from '@angular/core';
import { I18nService, Lang } from '../../../core/i18n/i18n.service';
import { BhashiniTranslatorService } from '../../../core/i18n/bhashini-translator.service';
import { IconComponent } from '../icon/icon.component';

/** Language picker for the government strip - switches the whole site via Bhashini. */
@Component({
  selector: 'app-language-select',
  imports: [IconComponent],
  template: `
    <div class="lang" translate="no">
      <button type="button" class="lang-btn" (click)="open.set(!open())" aria-haspopup="listbox" [attr.aria-expanded]="open()"
              [attr.aria-label]="'Language: ' + i18n.current().label" [title]="'Language / भाषा'">
        <app-icon name="languages" [size]="14" />
        <span>{{ i18n.current().native }}</span>
        @if (tr.pending() > 0) { <span class="spin" aria-hidden="true"></span> }
        <app-icon name="chevron-down" [size]="12" />
      </button>
      @if (open()) {
        <ul class="lang-pop" role="listbox" [attr.aria-activedescendant]="'lang-' + i18n.lang()">
          @for (l of i18n.languages; track l.code) {
            <li role="option" [id]="'lang-' + l.code" [attr.aria-selected]="l.code === i18n.lang()" [class.on]="l.code === i18n.lang()"
                tabindex="0" (click)="pick(l.code)" (keydown.enter)="pick(l.code)" (keydown.space)="pick(l.code); $event.preventDefault()">
              <b>{{ l.native }}</b><small>{{ l.label }}</small>
            </li>
          }
          <li class="credit" aria-hidden="true">Powered by Bhashini</li>
        </ul>
      }
      <span class="sr-only" aria-live="polite">{{ tr.pending() > 0 ? 'Translating page' : '' }}</span>
    </div>
  `,
  styles: [
    `
      :host { position: relative; display: inline-flex; }
      .lang-btn {
        display: inline-flex; align-items: center; gap: .3rem; height: 24px; padding: 0 .5rem; border-radius: 4px; cursor: pointer;
        border: 1px solid rgba(255, 255, 255, .35); background: rgba(255, 255, 255, .08); color: #fff; font: inherit; font-size: .75rem;
      }
      .lang-btn:hover { background: rgba(255, 255, 255, .2); }
      .lang-btn:focus-visible { outline: 2px solid #ffd36b; outline-offset: 2px; }
      .spin { width: 10px; height: 10px; border: 2px solid rgba(255, 255, 255, .35); border-top-color: #fff; border-radius: 50%; animation: s .8s linear infinite; }
      @keyframes s { to { transform: rotate(360deg); } }
      .lang-pop {
        position: absolute; right: 0; top: calc(100% + 6px); z-index: 1000; margin: 0; padding: .3rem; list-style: none;
        width: 230px; max-height: 60vh; overflow: auto; border-radius: 8px; background: var(--card, #fff); color: var(--ink, #1b1b1b);
        border: 1px solid var(--line, #ddd); box-shadow: 0 10px 30px rgba(0, 0, 0, .18);
      }
      .lang-pop li { display: flex; justify-content: space-between; align-items: baseline; gap: .5rem; padding: .4rem .55rem; border-radius: 6px; cursor: pointer; font-size: .85rem; }
      .lang-pop li:hover, .lang-pop li:focus-visible { background: var(--brand-l, #e8f3ec); outline: none; }
      .lang-pop li.on { box-shadow: inset 3px 0 0 var(--brand, #1b6b3a); font-weight: 600; }
      .lang-pop small { color: var(--muted, #666); font-size: .72rem; }
      .lang-pop .credit { justify-content: center; cursor: default; color: var(--muted, #666); font-size: .7rem; border-top: 1px solid var(--line, #eee); margin-top: .2rem; }
      .lang-pop .credit:hover { background: none; }
      .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); }
    `,
  ],
})
export class LanguageSelectComponent {
  readonly i18n = inject(I18nService);
  readonly tr = inject(BhashiniTranslatorService);
  readonly open = signal(false);
  private host = inject<ElementRef<HTMLElement>>(ElementRef);

  pick(code: Lang) {
    this.open.set(false);
    if (code !== this.i18n.lang()) this.i18n.set(code);
  }

  @HostListener('document:click', ['$event'])
  outside(e: Event) {
    if (this.open() && !this.host.nativeElement.contains(e.target as Node)) this.open.set(false);
  }

  @HostListener('document:keydown.escape')
  close() {
    this.open.set(false);
  }
}
