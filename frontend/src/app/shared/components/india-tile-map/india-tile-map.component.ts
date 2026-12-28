import { Component, computed, input, output } from '@angular/core';

export interface TileDatum {
  name: string;
  /** Legend band: 0 = <25%, 1 = 25-50%, 2 = 50-75%, 3 = >=75%, -1 / undefined = not available. */
  band?: number | null;
  percent?: number | null;
  detail?: string;
}

interface Tile {
  key: string;
  abbr: string;
  name: string;
  col: number;
  row: number;
}

const ALIASES: Record<string, string> = {
  NCTOFDELHI: 'DELHI', ORISSA: 'ODISHA', PONDICHERRY: 'PUDUCHERRY', JAMMUKASHMIR: 'JAMMUANDKASHMIR', ANDAMANNICOBAR: 'ANDAMANANDNICOBARISLANDS',
  DADRAANDNAGARHAVELI: 'DADRAANDNAGARHAVELIANDDAMANANDDIU', DAMANANDDIU: 'DADRAANDNAGARHAVELIANDDAMANANDDIU', UTTARANCHAL: 'UTTARAKHAND',
};

/** Equal-area tile cartogram of the 36 States/UTs (approximate geography, every State gets the same weight). */
const TILES: Tile[] = [
  ['JAMMU AND KASHMIR', 'JK', 2, 0], ['LADAKH', 'LA', 3, 0],
  ['CHANDIGARH', 'CH', 0, 1], ['PUNJAB', 'PB', 1, 1], ['HIMACHAL PRADESH', 'HP', 2, 1], ['UTTARAKHAND', 'UK', 3, 1],
  ['SIKKIM', 'SK', 5, 1], ['ARUNACHAL PRADESH', 'AR', 7, 1],
  ['RAJASTHAN', 'RJ', 0, 2], ['HARYANA', 'HR', 1, 2], ['DELHI', 'DL', 2, 2], ['UTTAR PRADESH', 'UP', 3, 2], ['BIHAR', 'BR', 4, 2],
  ['ASSAM', 'AS', 6, 2], ['NAGALAND', 'NL', 7, 2],
  ['GUJARAT', 'GJ', 0, 3], ['MADHYA PRADESH', 'MP', 1, 3], ['CHHATTISGARH', 'CG', 3, 3], ['JHARKHAND', 'JH', 4, 3],
  ['WEST BENGAL', 'WB', 5, 3], ['MEGHALAYA', 'ML', 6, 3], ['MANIPUR', 'MN', 7, 3],
  ['DADRA AND NAGAR HAVELI AND DAMAN AND DIU', 'DD', 0, 4], ['MAHARASHTRA', 'MH', 1, 4], ['TELANGANA', 'TS', 3, 4],
  ['ODISHA', 'OD', 4, 4], ['TRIPURA', 'TR', 6, 4], ['MIZORAM', 'MZ', 7, 4],
  ['GOA', 'GA', 0, 5], ['KARNATAKA', 'KA', 1, 5], ['ANDHRA PRADESH', 'AP', 2, 5],
  ['LAKSHADWEEP', 'LD', 0, 6], ['KERALA', 'KL', 1, 6], ['TAMIL NADU', 'TN', 2, 6], ['PUDUCHERRY', 'PY', 3, 6],
  ['ANDAMAN AND NICOBAR ISLANDS', 'AN', 6, 6],
].map(([name, abbr, col, row]) => ({ key: normalizeState(name as string), name: titleCase(name as string), abbr: abbr as string, col: col as number, row: row as number }));


export function normalizeState(name: string): string {
  const k = (name || '').toUpperCase().replace(/&/g, 'AND').replace(/[^A-Z]/g, '');
  return ALIASES[k] ?? k;
}

function titleCase(s: string) {
  return s.toLowerCase().replace(/\b(\w)/g, (m) => m.toUpperCase()).replace(/\bAnd\b/g, 'and');
}

export const BAND_LEGEND = [
  { band: 3, label: '> 75%' },
  { band: 2, label: '50 - 75%' },
  { band: 1, label: '25 - 50%' },
  { band: 0, label: '< 25%' },
  { band: -1, label: 'Not Available' },
];

@Component({
  selector: 'app-india-tile-map',
  templateUrl: './india-tile-map.component.html',
  styleUrl: './india-tile-map.component.scss',
})
export class IndiaTileMapComponent {
  readonly data = input<TileDatum[]>([]);
  readonly selected = input<string | null>(null);
  readonly pick = output<TileDatum & { tile: string }>();
  readonly legend = BAND_LEGEND;

  readonly tiles = computed(() => {
    const byKey = new Map(this.data().map((d) => [normalizeState(d.name), d]));
    return TILES.map((t) => {
      const d = byKey.get(t.key);
      const band = d?.band ?? -1;
      return { ...t, datum: d, band: band < 0 ? -1 : Math.min(3, band) };
    });
  });

  tip(t: { name: string; datum?: TileDatum }): string {
    if (!t.datum || t.datum.percent == null) return `${t.name}: not available`;
    return `${t.name}: ${t.datum.percent}% monitored` + (t.datum.detail ? ` (${t.datum.detail})` : '');
  }

  isSelected(t: { key: string }) {
    const s = this.selected();
    return !!s && normalizeState(s) === t.key;
  }

  click(t: { key: string; name: string; datum?: TileDatum }) {
    this.pick.emit({ ...(t.datum ?? { name: t.name }), tile: t.key });
  }
}
