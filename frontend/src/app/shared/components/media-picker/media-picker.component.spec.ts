import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { MediaPickerComponent } from './media-picker.component';

describe('MediaPickerComponent', () => {
  let fixture: ComponentFixture<MediaPickerComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [MediaPickerComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(MediaPickerComponent);
  });

  it('should create', () => {
    expect(fixture.componentInstance).toBeTruthy();
  });
});
