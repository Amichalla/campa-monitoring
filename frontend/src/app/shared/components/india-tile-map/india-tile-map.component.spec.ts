import { TestBed } from '@angular/core/testing';
import { IndiaTileMapComponent, normalizeState } from './india-tile-map.component';

describe('IndiaTileMapComponent', () => {
  it('normalises state names and aliases', () => {
    expect(normalizeState('Jammu & Kashmir')).toBe('JAMMUANDKASHMIR');
    expect(normalizeState('NCT of Delhi')).toBe('DELHI');
    expect(normalizeState('Orissa')).toBe('ODISHA');
  });

  it('renders 36 tiles and colours by band', () => {
    TestBed.configureTestingModule({ imports: [IndiaTileMapComponent] });
    const f = TestBed.createComponent(IndiaTileMapComponent);
    f.componentRef.setInput('data', [{ name: 'LADAKH', band: 3, percent: 80 }, { name: 'Uttarakhand', band: 0, percent: 10 }]);
    f.detectChanges();
    const tiles = f.nativeElement.querySelectorAll('.tile');
    expect(tiles.length).toBe(36);
    const la = [...tiles].find((t: any) => t.textContent.trim() === 'LA') as HTMLElement;
    expect(la.dataset['band']).toBe('3');
    const mh = [...tiles].find((t: any) => t.textContent.trim() === 'MH') as HTMLElement;
    expect(mh.dataset['band']).toBe('-1');
  });
});
