import { Injectable, signal } from '@angular/core';

export type Theme = 'light' | 'dark';
export const THEME_KEY = 'ui.theme';

/** Light / dark theme persisted per device; applied as <html data-theme>. Defaults to the OS preference. */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  readonly theme = signal<Theme>(ThemeService.initial());

  constructor() {
    this.apply(this.theme());
  }

  private static initial(): Theme {
    try {
      const saved = localStorage.getItem(THEME_KEY);
      if (saved === 'light' || saved === 'dark') return saved;
      return window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
    } catch {
      return 'light';
    }
  }

  toggle() {
    this.set(this.theme() === 'dark' ? 'light' : 'dark');
  }

  set(t: Theme) {
    this.theme.set(t);
    localStorage.setItem(THEME_KEY, t);
    this.apply(t);
  }

  private apply(t: Theme) {
    document.documentElement.setAttribute('data-theme', t);
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', t === 'dark' ? '#0f1612' : '#1b5e36');
  }
}
