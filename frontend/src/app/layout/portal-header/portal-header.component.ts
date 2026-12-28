import { Component, OnInit, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { TranslatePipe } from '../../core/i18n/i18n.service';
import { LanguageSelectComponent } from '../../shared/components/language-select/language-select.component';

export type FontSize = 'sm' | 'md' | 'lg';
export const FONT_KEY = 'ui.font';

/** Applies the persisted A- / A / A+ preference to <html data-font>. */
export function applyFontSize(f: FontSize) {
  if (f === 'md') document.documentElement.removeAttribute('data-font');
  else document.documentElement.setAttribute('data-font', f);
}

/**
 * Government strip + portal masthead used on the login page and inside the application shell (FRS screen designs).
 *
 * <app-portal-header>
 *   <span govRight>...user menu...</span>
 *   <button headAction>...burger...</button>
 * </app-portal-header>
 */
@Component({
  selector: 'app-portal-header',
  imports: [IconComponent, RouterLink, TranslatePipe, LanguageSelectComponent],
  templateUrl: './portal-header.component.html',
  styleUrl: './portal-header.component.scss',
})
export class PortalHeaderComponent implements OnInit {
  readonly homeLink = input<string>('/dashboard');
  readonly font = signal<FontSize>((localStorage.getItem(FONT_KEY) as FontSize) || 'md');

  ngOnInit() {
    applyFontSize(this.font());
  }

  setFont(f: FontSize) {
    this.font.set(f);
    localStorage.setItem(FONT_KEY, f);
    applyFontSize(f);
  }
}
