import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { LogframeDesignerComponent, PaletteTile, definitionErrors, emptyDefinition, newBlock, slugKey } from './logframe-designer.component';
import { FieldBlock } from '../../../core/models/logframe.models';

const tile = (type: string, label = type): PaletteTile => ({ kind: 'field', type, label, icon: 'type', hasOptions: false });

describe('log frame designer helpers', () => {
  it('creates unique slug keys', () => {
    expect(slugKey('Area planted (ha)', new Set())).toBe('area_planted_ha');
    expect(slugKey('Area', new Set(['area', 'area_2']))).toBe('area_3');
    expect(slugKey('***', new Set())).toBe('field');
  });

  it('creates blocks with defaults', () => {
    const sel = newBlock(tile('select', 'Status'), new Set()) as FieldBlock;
    expect(sel.options?.length).toBe(2);
    expect(sel.key).toBe('status');
    const ind = newBlock({ kind: 'indicator', type: 'indicator', label: 'x', icon: 'target', hasOptions: false }, new Set());
    expect(ind.kind).toBe('indicator');
  });

  it('mirrors backend validation', () => {
    const def = emptyDefinition();
    expect(definitionErrors(def, ['STD'])[0]).toContain('is empty');
    def.sections[0].items.push({ kind: 'indicator', id: 'a', work: 'Survival', indicator: '% surviving', band: 'XX', method: '', evidence: [] });
    expect(definitionErrors(def, ['STD'])[0]).toContain("unknown score band 'XX'");
    (def.sections[0].items[0] as { band: string }).band = 'STD';
    def.sections[0].items.push({ kind: 'field', id: 'b', key: 'k', label: 'Pick', type: 'radio', required: false, options: [] });
    expect(definitionErrors(def, ['STD'])).toEqual(["Field 'Pick' needs options"]);
  });
});

describe('LogframeDesignerComponent', () => {
  it('adds blocks by tapping a palette tile', () => {
    TestBed.configureTestingModule({
      imports: [LogframeDesignerComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const f = TestBed.createComponent(LogframeDesignerComponent);
    f.detectChanges();
    TestBed.inject(HttpTestingController).expectOne('/api/logframes/meta').flush({
      bands: { STD: { label: 'Standard', thresholds: [20, 40, 60, 80, 90], inverse: false, mode: 'percent' } },
      fieldTypes: [{ type: 'number', label: 'Number', icon: 'hash', hasOptions: false }],
      evidence: ['Geo-tagged photo'],
      categories: ['Plantation'],
    });
    const c = f.componentInstance;
    c.addTile(c.palette()[0]);
    c.addTile(tile('number', 'Area'));
    expect(c.def.sections[0].items.map((i) => i.kind)).toEqual(['indicator', 'field']);
    expect(c.stats()).toEqual({ sections: 1, indicators: 1, fields: 1 });
    expect(c.dirty()).toBe(true);
    expect(c.selected()?.item?.kind).toBe('field');
  });
});
