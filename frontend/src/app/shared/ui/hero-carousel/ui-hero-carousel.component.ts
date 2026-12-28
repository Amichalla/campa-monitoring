import { Component, OnDestroy, OnInit, computed, input, signal } from '@angular/core';
import { IconComponent } from '../../components/icon/icon.component';

export interface HeroSlide {
  image: string;
  /** Smaller image for phones (optional). */
  imageSm?: string;
  title: string;
  /** Highlighted (leaf-green) tail of the title, e.g. "Greener Tomorrow". */
  accent?: string;
  /** Pipe separated tagline, e.g. "Transparent | Accountable | Sustainable". */
  tagline?: string;
  alt?: string;
}

export const DEFAULT_HERO_SLIDES: HeroSlide[] = [
  { image: 'assets/hero/hero-river-valley.jpg', imageSm: 'assets/hero/hero-river-valley-sm.jpg', title: 'Restoring Forests for a', accent: 'Greener Tomorrow', tagline: 'Transparent | Accountable | Sustainable', alt: 'Forested river valley' },
  { image: 'assets/hero/hero-evergreen-forest.jpg', imageSm: 'assets/hero/hero-evergreen-forest-sm.jpg', title: 'Monitoring Today for', accent: 'Greener Tomorrow', tagline: 'Evaluate | Validate | Support', alt: 'Evergreen forest hills' },
  { image: 'assets/hero/hero-garhwal-valley.jpg', imageSm: 'assets/hero/hero-garhwal-valley-sm.jpg', title: 'Sustainable Forests for a', accent: 'Better Tomorrow', tagline: 'Monitor | Conserve | Restore', alt: 'Himalayan forest valley' },
];

/** Auto-playing hero slider with prev/next and dots (pauses on hover / reduced motion). */
@Component({
  selector: 'app-ui-hero-carousel',
  imports: [IconComponent],
  templateUrl: './ui-hero-carousel.component.html',
  styleUrl: './ui-hero-carousel.component.scss',
})
export class UiHeroCarouselComponent implements OnInit, OnDestroy {
  readonly slides = input<HeroSlide[]>(DEFAULT_HERO_SLIDES);
  readonly intervalMs = input(6000);
  readonly compact = input(false);

  readonly index = signal(0);
  readonly current = computed(() => this.slides()[this.index()] ?? null);
  private timer: ReturnType<typeof setInterval> | null = null;
  private paused = false;

  ngOnInit(): void {
    const reduce = typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (!reduce && this.slides().length > 1) {
      this.timer = setInterval(() => !this.paused && this.next(), this.intervalMs());
    }
  }

  ngOnDestroy(): void {
    if (this.timer) clearInterval(this.timer);
  }

  next(): void {
    const n = this.slides().length;
    if (n) this.index.set((this.index() + 1) % n);
  }

  prev(): void {
    const n = this.slides().length;
    if (n) this.index.set((this.index() - 1 + n) % n);
  }

  go(i: number): void {
    this.index.set(i);
  }

  pause(p: boolean): void {
    this.paused = p;
  }

  taglineParts(t?: string): string[] {
    return (t || '').split('|').map((x) => x.trim()).filter(Boolean);
  }
}
