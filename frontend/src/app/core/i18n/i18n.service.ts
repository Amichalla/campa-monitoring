import { Injectable, Pipe, PipeTransform, inject, signal } from '@angular/core';
import { HI } from './i18n.hi';
import { BhashiniTranslatorService } from './bhashini-translator.service';

/** ISO / Bhashini language code ('en', 'hi', 'ta', ...). */
export type Lang = string;
export const LANG_KEY = 'ui.lang';

export interface LanguageOption {
  code: Lang;
  label: string;
  native: string;
}

/** English + the 22 scheduled languages supported by Bhashini. */
export const LANGUAGES: LanguageOption[] = [
  { code: 'en', label: 'English', native: 'English' },
  { code: 'hi', label: 'Hindi', native: 'हिन्दी' },
  { code: 'as', label: 'Assamese', native: 'অসমীয়া' },
  { code: 'bn', label: 'Bengali', native: 'বাংলা' },
  { code: 'brx', label: 'Bodo', native: 'बड़ो' },
  { code: 'doi', label: 'Dogri', native: 'डोगरी' },
  { code: 'gom', label: 'Konkani', native: 'कोंकणी' },
  { code: 'gu', label: 'Gujarati', native: 'ગુજરાતી' },
  { code: 'kn', label: 'Kannada', native: 'ಕನ್ನಡ' },
  { code: 'ks', label: 'Kashmiri', native: 'कश्मीरी' },
  { code: 'mai', label: 'Maithili', native: 'मैथिली' },
  { code: 'ml', label: 'Malayalam', native: 'മലയാളം' },
  { code: 'mni', label: 'Manipuri', native: 'মণিপুরী' },
  { code: 'mr', label: 'Marathi', native: 'मराठी' },
  { code: 'ne', label: 'Nepali', native: 'नेपाली' },
  { code: 'or', label: 'Odia', native: 'ଓଡ଼ିଆ' },
  { code: 'pa', label: 'Punjabi', native: 'ਪੰਜਾਬੀ' },
  { code: 'sa', label: 'Sanskrit', native: 'संस्कृतम्' },
  { code: 'sat', label: 'Santali', native: 'ᱥᱟᱱᱛᱟᱲᱤ' },
  { code: 'sd', label: 'Sindhi', native: 'سنڌي' },
  { code: 'ta', label: 'Tamil', native: 'தமிழ்' },
  { code: 'te', label: 'Telugu', native: 'తెలుగు' },
  { code: 'ur', label: 'Urdu', native: 'اردو' },
];

/**
 * Portal language (GIGW multilingual requirement).
 * - Hindi UI chrome comes from the curated dictionary (i18n.hi.ts) through the `t` pipe.
 * - Everything else on the page - and every other language - is translated live by Bhashini
 *   (see BhashiniTranslatorService), so the whole site follows the selected language.
 */
@Injectable({ providedIn: 'root' })
export class I18nService {
  private translator = inject(BhashiniTranslatorService);
  readonly lang = signal<Lang>(I18nService.initial());
  readonly languages = LANGUAGES;

  constructor() {
    this.apply(this.lang());
  }

  private static initial(): Lang {
    try {
      const l = localStorage.getItem(LANG_KEY);
      return l && LANGUAGES.some((x) => x.code === l) ? l : 'en';
    } catch {
      return 'en';
    }
  }

  set(l: Lang) {
    if (!LANGUAGES.some((x) => x.code === l)) l = 'en';
    this.lang.set(l);
    try {
      localStorage.setItem(LANG_KEY, l);
    } catch {
      // storage unavailable - language still applies for this session
    }
    this.apply(l);
  }

  toggle() {
    this.set(this.lang() === 'en' ? 'hi' : 'en');
  }

  current(): LanguageOption {
    return LANGUAGES.find((x) => x.code === this.lang()) ?? LANGUAGES[0];
  }

  /** Translates a key; `{name}` placeholders are filled from params. */
  t(key: string, params?: Record<string, string | number>): string {
    let s = this.lang() === 'hi' ? HI[key] ?? key : key;
    if (params) for (const [k, v] of Object.entries(params)) s = s.replaceAll(`{${k}}`, String(v));
    return s;
  }

  private apply(l: Lang) {
    if (typeof document === 'undefined') return;
    document.documentElement.lang = l;
    // Run after the current render so Angular has painted the text for the new language first.
    const start = () => this.translator.use(l);
    if (document.body) setTimeout(start);
    else document.addEventListener('DOMContentLoaded', start, { once: true });
  }
}

/** `{{ 'Dashboard' | t }}` - impure so it re-renders when the language signal changes. */
@Pipe({ name: 't', pure: false })
export class TranslatePipe implements PipeTransform {
  private i18n = inject(I18nService);

  transform(key: string | null | undefined, params?: Record<string, string | number>): string {
    return key ? this.i18n.t(key, params) : '';
  }
}