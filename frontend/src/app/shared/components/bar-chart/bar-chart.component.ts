import { Component, computed, input } from '@angular/core';

export interface BarDatum {
  label: string;
  value: number;
  color?: string;
}

/** Lightweight responsive CSS bar chart (no chart library needed, prints nicely). */
@Component({
  selector: 'app-bar-chart',
  templateUrl: './bar-chart.component.html',
  styleUrl: './bar-chart.component.scss',
})
export class BarChartComponent {
  data = input<BarDatum[]>([]);
  color = input('#2e7d32');
  max = computed(() => Math.max(1, ...this.data().map((d) => d.value)));
}

