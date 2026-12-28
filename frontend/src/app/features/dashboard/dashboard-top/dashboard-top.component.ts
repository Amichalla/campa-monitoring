import { Component, computed, input } from '@angular/core';
import { StatCardDto } from '../../../core/models/monitoring.models';
import { DEFAULT_HERO_SLIDES, HeroSlide, UiHeroCarouselComponent, UiStatCardComponent, StatTone } from '../../../shared/ui';
import { formatStat } from '../../../shared/utils/format';

const TONES: StatTone[] = ['green', 'teal', 'earth', 'green', 'blue', 'amber'];

/** Hero slider + KPI tiles row shared by the National, State/UT and TPM&E dashboards. */
@Component({
  selector: 'app-dashboard-top',
  imports: [UiHeroCarouselComponent, UiStatCardComponent],
  templateUrl: './dashboard-top.component.html',
  styleUrl: './dashboard-top.component.scss',
})
export class DashboardTopComponent {
  readonly stats = input<StatCardDto[] | null>(null);
  readonly slides = input<HeroSlide[]>(DEFAULT_HERO_SLIDES);
  readonly links = input<Record<string, string>>({});
  readonly skeletons = input(6);

  readonly cards = computed(() =>
    (this.stats() ?? []).map((s, i) => ({ ...s, display: formatStat(s.value, s.format), tone: TONES[i % TONES.length], link: this.links()[s.key] ?? null })),
  );
  readonly placeholders = computed(() => Array.from({ length: this.skeletons() }, (_, i) => i));
}
