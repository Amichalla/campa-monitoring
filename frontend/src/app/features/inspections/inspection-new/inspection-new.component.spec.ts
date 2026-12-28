import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { InspectionNewComponent } from './inspection-new.component';

describe('InspectionNewComponent', () => {
  let fixture: ComponentFixture<InspectionNewComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [InspectionNewComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(InspectionNewComponent);
  });

  it('should create', () => {
    expect(fixture.componentInstance).toBeTruthy();
  });
});
