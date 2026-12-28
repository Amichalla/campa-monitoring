import { Component, input } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';
import { IconComponent } from '../../components/icon/icon.component';

export type StatTone = 'green' | 'blue' | 'earth' | 'amber' | 'red' | 'teal';

/**
 * KPI tile from the dashboards ("12,500 Projects Approved").
 *
 * <app-ui-stat-card icon="tree" [value]="12500" label="Projects Approved" />
 */
@Component({
  selector: 'app-ui-stat-card',
  imports: [IconComponent, RouterLink, NgTemplateOutlet],
  templateUrl: './ui-stat-card.component.html',
  styleUrl: './ui-stat-card.component.scss',
})
export class UiStatCardComponent {
  readonly icon = input<string>('chart');
  readonly value = input<string | number | null>(null);
  readonly label = input<string>('');
  readonly sublabel = input<string>('');
  readonly tone = input<StatTone>('green');
  readonly link = input<string | null>(null);
  readonly loading = input(false);

  display(v: string | number | null): string {
    if (v === null || v === undefined || v === '') return '—';
    return typeof v === 'number' ? v.toLocaleString('en-IN') : v;
  }
}
