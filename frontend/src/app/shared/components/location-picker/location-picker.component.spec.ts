import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { LocationPickerComponent } from './location-picker.component';
import { MasterApi } from '../../../core/services/http/master.api';
import { LocationValue } from '../../../core/models/master.models';

@Component({
  imports: [LocationPickerComponent, FormsModule],
  template: `<app-location-picker [(ngModel)]="loc" />`,
})
class HostComponent {
  loc: LocationValue | null = null;
}

const fakeMaster = {
  states: async () => [{ id: 34, code: 5, name: 'UTTARAKHAND', abbr: 'UK', type: 'S' }],
  circles: async (stateId: number) => [{ circleId: 65538, stateId, name: 'Garhwal' }],
  divisions: async (stateId: number, circleId?: number | null) =>
    [{ divId: 1001, circleId: 65538, stateId, name: 'Lansdowne' }, { divId: 1002, circleId: 65599, stateId, name: 'Ramnagar' }]
      .filter((d) => !circleId || d.circleId === circleId),
};

async function settle(f: { detectChanges(): void; whenStable(): Promise<any> }) {
  for (let i = 0; i < 3; i++) {
    f.detectChanges();
    await f.whenStable();
    await new Promise((r) => setTimeout(r));
  }
  f.detectChanges();
}

function choose(sel: HTMLSelectElement, label: string) {
  const i = Array.from(sel.options).findIndex((o) => o.textContent?.trim() === label);
  sel.value = sel.options[i].value;
  sel.dispatchEvent(new Event('change'));
}

describe('LocationPickerComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({
    imports: [HostComponent],
    providers: [{ provide: MasterApi, useValue: fakeMaster }],
  }));

  it('cascades State → Circle → Division and emits names with ids', async () => {
    const f = TestBed.createComponent(HostComponent);
    await settle(f);
    const selects = (): HTMLSelectElement[] => Array.from(f.nativeElement.querySelectorAll('select'));
    expect(selects().length).toBe(3);
    expect(selects()[1].disabled).toBe(true);

    choose(selects()[0], 'Uttarakhand');
    await settle(f);
    expect(f.componentInstance.loc).toEqual(partialOf({ stateId: 34, stateName: 'Uttarakhand', circleId: null, divId: null }));
    expect(selects()[2].options.length).toBe(3);

    choose(selects()[1], 'Garhwal');
    await settle(f);
    expect(f.componentInstance.loc?.circleId).toBe(65538);
    expect(selects()[2].options.length).toBe(2);

    choose(selects()[2], 'Lansdowne');
    await settle(f);
    expect(f.componentInstance.loc).toEqual(partialOf({ stateId: 34, circleId: 65538, circleName: 'Garhwal', divId: 1001, divisionName: 'Lansdowne' }));
  });

  it('fills the circle when a division is picked without one', async () => {
    const f = TestBed.createComponent(HostComponent);
    await settle(f);
    const selects = (): HTMLSelectElement[] => Array.from(f.nativeElement.querySelectorAll('select'));
    choose(selects()[0], 'Uttarakhand');
    await settle(f);
    choose(selects()[2], 'Lansdowne');
    await settle(f);
    expect(f.componentInstance.loc?.circleName).toBe('Garhwal');
  });
});

function partialOf(partial: Partial<LocationValue>) {
  return expect.objectContaining(partial);
}
