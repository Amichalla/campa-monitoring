import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { HomeComponent } from './home.component';
import { AuthService } from '../../../core/services/auth.service';

describe('HomeComponent', () => {
  const kindFor = (role: string | null) => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ imports: [HomeComponent], providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    const auth = TestBed.inject(AuthService);
    auth.user.set(role ? ({ id: 1, username: 'u', fullName: 'U', role, roleLabel: role, source: 'LOCAL' } as any) : null);
    return TestBed.createComponent(HomeComponent).componentInstance.kind();
  };

  it('maps roles to dashboards', () => {
    expect(kindFor('NATIONAL_ADMIN')).toBe('national');
    expect(kindFor('CEO')).toBe('national');
    expect(kindFor('STATE_REVIEWER')).toBe('state');
    expect(kindFor('GROUND_WORKER')).toBe('entity');
    expect(kindFor('DFO')).toBe('operations');
  });
});
