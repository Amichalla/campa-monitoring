import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { WorkActivitiesComponent } from './work-activities.component';

describe('WorkActivitiesComponent', () => {
  let fixture: ComponentFixture<WorkActivitiesComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [WorkActivitiesComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(WorkActivitiesComponent);
  });

  it('should create', () => {
    expect(fixture.componentInstance).toBeTruthy();
  });

  it('shows a form column and emits the activity to open', () => {
    const base = { description: '', campaActivityId: 1, logframeCode: 'ACT-WATCH', logframeName: 'Watch', hasForm: true, score: null, inspector: null };
    fixture.componentRef.setInput('work', { activities: [{ id: 1, name: 'Watch and Ward', kml: [] }, { id: 2, name: 'Watch and Ward', kml: [] }] } as any);
    fixture.componentRef.setInput('forms', [
      { ...base, seq: 1, name: 'Watch and Ward', inspectionId: 9, status: 'APPROVED' },
      { ...base, seq: 2, name: 'Watch and Ward', inspectionId: null, status: null },
    ]);
    fixture.componentRef.setInput('canOpen', true);
    fixture.detectChanges();
    const c = fixture.componentInstance;
    expect(c.progress()).toEqual({ done: 1, total: 2, pct: 50 });
    let opened = 0;
    c.openForm.subscribe((s) => (opened = s));
    const buttons = fixture.nativeElement.querySelectorAll('td.formcol button');
    expect(buttons.length).toBe(1);
    buttons[0].click();
    expect(opened).toBe(2);
  });
});
