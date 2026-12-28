import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { DynamicFormComponent, matchCondition } from './dynamic-form.component';

describe('DynamicFormComponent', () => {
  let fixture: ComponentFixture<DynamicFormComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [DynamicFormComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(DynamicFormComponent);
  });

  it('should create', () => {
    expect(fixture.componentInstance).toBeTruthy();
  });

  it('hides fields and enforces requiredIf only while conditions hold', () => {
    const schema = {
      title: 'T',
      sections: [{
        id: 's', title: 'S', fields: [
          { key: 'planted', label: 'Planted', type: 'number' },
          { key: 'stage', label: 'Stage', type: 'select', options: ['Pre', 'Post'] },
          { key: 'survival', label: 'Survival', type: 'number', showIf: { key: 'stage', values: ['Post'] }, requiredIf: { key: 'planted', op: 'gt' as const, values: [0] } },
        ],
      }],
    };
    const answers: any = { planted: 10, stage: 'Pre' };
    fixture.componentRef.setInput('schema', schema);
    fixture.componentRef.setInput('answers', answers);
    const c = fixture.componentInstance;
    expect(c.validate()).toEqual([]);
    c.set(answers, 'stage', 'Post');
    expect(c.validate()).toEqual(['S: Survival']);
    c.set(answers, 'planted', 0);
    expect(c.validate()).toEqual([]);
  });

  it('supports repeatable sections, formulas and interval photos', () => {
    const schema = {
      title: 'T',
      sections: [
        { id: 'a', title: 'Fencing', fields: [{ key: 'types', label: 'No. of types', type: 'number' }] },
        {
          id: 'b', title: 'Fencing type', repeatable: true, key: 'fence', rowsFromKey: 'types', fields: [
            { key: 'kind', label: 'Type', type: 'select', options: ['Trench', 'Wire'], required: true },
            { key: 'depth', label: 'Depth', type: 'number', showIf: { key: 'kind', values: ['Trench'] }, required: true },
            { key: 'len', label: 'Length', type: 'number' },
            { key: 'pct', label: 'Done %', type: 'formula', formula: '{len} / 200 * 100' },
            { key: 'pics', label: 'Photos', type: 'interval_photo', lengthKey: 'len', intervalMode: 'fixed' as const, interval: 100, required: true },
          ],
        },
      ],
    };
    const answers: any = { types: 2 };
    fixture.componentRef.setInput('schema', schema);
    fixture.componentRef.setInput('answers', answers);
    fixture.detectChanges();
    const c = fixture.componentInstance;
    expect(answers.fence.length).toBe(2);
    const row = answers.fence[0];
    c.set(row, 'kind', 'Wire');
    c.set(row, 'len', 100);
    expect(row.pct).toBe(50);
    let miss = c.validate();
    expect(miss).toContain('Fencing type #1: Photos');
    expect(miss).not.toContain('Fencing type #1: Depth');
    c.set(row, 'pics', { points: [{ atM: 0, fileId: 1 }, { atM: 100, fileId: 2 }] });
    miss = c.validate();
    expect(miss).not.toContain('Fencing type #1: Photos');
    expect(miss).toContain('Fencing type #2: Type');
  });
});

describe('matchCondition', () => {
  it('supports legacy and operator rules', () => {
    expect(matchCondition({ key: 'a', values: ['Yes'] }, { a: 'yes' })).toBe(true);
    expect(matchCondition({ key: 'a' }, {})).toBe(false);
    expect(matchCondition({ key: 'm', op: 'nin', values: ['C'] }, { m: ['A', 'B'] })).toBe(true);
    expect(matchCondition({ key: 'n', op: 'lte', values: ['5'] }, { n: '4.5' })).toBe(true);
    expect(matchCondition({ key: 'n', op: 'empty' }, { n: '' })).toBe(true);
  });
});
