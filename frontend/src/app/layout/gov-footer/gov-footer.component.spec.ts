import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { GovFooterComponent } from './gov-footer.component';

describe('GovFooterComponent', () => {
  let fixture: ComponentFixture<GovFooterComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GovFooterComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(GovFooterComponent);
  });

  it('should create', () => {
    expect(fixture.componentInstance).toBeTruthy();
  });
});
