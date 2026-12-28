import { Component, computed, input } from '@angular/core';

interface BarDatum {
  label: string;
  value: number;
  color?: string;
}

/** Donut chart via conic-gradient. */
@Component({
  selector: 'app-donut',
  templateUrl: './donut.component.html',
  styleUrl: './donut.component.scss',
})
export class DonutComponent {
  data = input<BarDatum[]>([]);
  caption = input('total');
  palette = ['#2e7d32', '#f9a825', '#0277bd', '#c62828', '#6a1b9a', '#00838f', '#ef6c00', '#558b2f', '#4e342e', '#455a64'];
  total = computed(() => this.data().reduce((s, d) => s + d.value, 0));
  gradient = computed(() => {
    const t = this.total();
    if (!t) return 'conic-gradient(var(--line) 0 100%)';
    let acc = 0;
    const parts = this.data().map((d, i) => {
      const from = (acc / t) * 100;
      acc += d.value;
      return `${d.color || this.palette[i % this.palette.length]} ${from}% ${(acc / t) * 100}%`;
    });
    return `conic-gradient(${parts.join(',')})`;
  });
}
