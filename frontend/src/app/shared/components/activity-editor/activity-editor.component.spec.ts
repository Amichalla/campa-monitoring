import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { ActivityEditorComponent } from './activity-editor.component';

describe('ActivityEditorComponent', () => {
  let fixture: ComponentFixture<ActivityEditorComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ActivityEditorComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(ActivityEditorComponent);
  });

  it('should create', () => {
    expect(fixture.componentInstance).toBeTruthy();
  });
});
