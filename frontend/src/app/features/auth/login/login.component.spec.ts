import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { LOGIN_TYPES, LoginComponent } from './login.component';

describe('LoginComponent', () => {
  let fixture: ComponentFixture<LoginComponent>;
  let http: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [LoginComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(LoginComponent);
    http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  });

  it('routes authorities through PARIVESH and entities through local login', () => {
    expect(LOGIN_TYPES.find((t) => t.value === 'STATE')!.channel).toBe('parivesh');
    expect(LOGIN_TYPES.find((t) => t.value === 'TPME')!.channel).toBe('tpme');
  });

  it('requires a login type, username, password and captcha', () => {
    const c = fixture.componentInstance;
    c.username = 'u';
    c.password = 'p';
    c.captcha = 'X';
    expect(c.canSubmit()).toBe(false);
    c.setType('TPME');
    expect(c.canSubmit()).toBe(true);
  });

  it('rejects an account whose role does not match the selected type', async () => {
    const c = fixture.componentInstance;
    c.setType('NATIONAL');
    c.username = 'dfo@x.in';
    c.password = 'secret';
    c.captcha = (c as any).captchaText;
    const done = c.submit();
    http.expectOne('/api/auth/parivesh').flush({ token: 't', user: { id: 1, username: 'dfo', fullName: 'D', role: 'DFO', roleLabel: 'DFO', source: 'PARIVESH' } });
    await done;
    expect(c.error()).toContain('Division (DFO)');
    expect(localStorage.getItem('campa.token')).toBeNull();
  });

  it('checks the captcha in the browser without calling the server', async () => {
    const c = fixture.componentInstance;
    c.setType('TPME');
    c.username = 'u';
    c.password = 'p';
    c.captcha = 'WRONG';
    await c.submit();
    http.expectNone('/api/auth/login');
    expect(c.error()).toContain('Incorrect captcha');
  });
});

