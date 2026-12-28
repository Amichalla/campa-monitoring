import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { NATIONAL, Role, ROLE_LABELS, TPME } from '../../../core/models/models';
import { captchaMatches, makeCaptcha } from '../../../shared/captcha';
import { IconComponent } from '../../../shared/components/icon/icon.component';
import { UiHeroCarouselComponent, UiSelectComponent } from '../../../shared/ui';
import { PortalHeaderComponent } from '../../../layout/portal-header/portal-header.component';
import { GovFooterComponent } from '../../../layout/gov-footer/gov-footer.component';

export type LoginAs = 'NATIONAL' | 'STATE' | 'DFO' | 'TPME' | 'ADMIN';

interface LoginType {
  value: LoginAs;
  label: string;
  hint: string;
  channel: 'parivesh' | 'tpme';
  roles: Role[];
}

/** FRS 8.3.3 role based login: authorities sign in through PARIVESH SSO, TPM&E entities with CAMPA-issued credentials. */
export const LOGIN_TYPES: LoginType[] = [
  { value: 'NATIONAL', label: 'National Authority', hint: 'PARIVESH credentials', channel: 'parivesh', roles: [...NATIONAL] },
  { value: 'STATE', label: 'State & UT Authority', hint: 'PARIVESH credentials', channel: 'parivesh', roles: ['STATE_REVIEWER'] },
  { value: 'DFO', label: 'Division (DFO)', hint: 'PARIVESH credentials', channel: 'parivesh', roles: ['DFO'] },
  { value: 'TPME', label: 'TPM&E Entity', hint: 'Credentials issued by National CAMPA', channel: 'tpme', roles: [...TPME] },
  { value: 'ADMIN', label: 'Portal Administrator', hint: 'CAMPA administrator account', channel: 'tpme', roles: ['NATIONAL_ADMIN', 'CEO'] },
];

@Component({
  selector: 'app-login',
  imports: [IconComponent, FormsModule, PortalHeaderComponent, GovFooterComponent, UiHeroCarouselComponent, UiSelectComponent],
  templateUrl: './login.component.html',
  styleUrl: './login.component.scss',
})
export class LoginComponent implements OnInit {
  private auth = inject(AuthService);
  private router = inject(Router);
  private route = inject(ActivatedRoute);

  readonly types = LOGIN_TYPES;
  readonly typeOptions = LOGIN_TYPES.map((t) => ({ value: t.value, label: t.label, hint: t.hint }));
  readonly features = [
    { icon: 'tree', label: 'Conserve', sub: 'Natural Resources' },
    { icon: 'bars', label: 'Monitor', sub: 'Project Outcomes' },
    { icon: 'sprout', label: 'Restore', sub: 'Degraded Forests' },
    { icon: 'users', label: 'Sustainable', sub: 'Future' },
  ];

  loginAs = signal<LoginAs | null>(null);
  busy = signal(false);
  show = signal(false);
  forgot = signal(false);
  error = signal('');
  captchaImg = signal('');
  username = '';
  password = '';
  captcha = '';
  private captchaText = '';

  type = computed(() => LOGIN_TYPES.find((t) => t.value === this.loginAs()) ?? null);

  constructor() {
    if (this.auth.loggedIn()) this.router.navigateByUrl('/dashboard');
    const q = this.route.snapshot.queryParamMap;
    const as = (q.get('as') || '').toUpperCase() as LoginAs;
    if (LOGIN_TYPES.some((t) => t.value === as)) this.loginAs.set(as);
    else if (q.get('mode') === 'parivesh') this.loginAs.set('NATIONAL');
    else if (q.get('mode') === 'tpme') this.loginAs.set('TPME');
  }

  ngOnInit() {
    this.loadCaptcha();
  }

  setType(v: LoginAs | null) {
    this.loginAs.set(v);
    this.error.set('');
    this.forgot.set(false);
  }

  loadCaptcha() {
    this.captcha = '';
    const c = makeCaptcha();
    this.captchaText = c.text;
    this.captchaImg.set(c.image);
  }

  canSubmit(): boolean {
    return !!this.type() && !!this.username.trim() && !!this.password && !!this.captcha.trim() && !this.busy();
  }

  async submit() {
    const t = this.type();
    if (!t) {
      this.error.set('Select the user type in "Login As".');
      return;
    }
    if (!captchaMatches(this.captchaText, this.captcha)) {
      this.error.set('Incorrect captcha, please try again');
      this.loadCaptcha();
      return;
    }
    this.busy.set(true);
    this.error.set('');
    try {
      const user = await this.auth.login(this.username.trim(), this.password, t.channel, t.value);
      if (!t.roles.includes(user.role)) {
        this.auth.logout(false);
        const right = LOGIN_TYPES.find((x) => x.roles.includes(user.role));
        throw new Error(
          `This account is registered as ${ROLE_LABELS[user.role] ?? user.role}` + (right ? `. Select "${right.label}" in Login As.` : '.'),
        );
      }
      this.router.navigateByUrl(this.route.snapshot.queryParamMap.get('returnUrl') || '/dashboard');
    } catch (e) {
      this.error.set(e instanceof Error && !(e as any).status ? e.message : errorMessage(e));
      this.loadCaptcha();
    } finally {
      this.busy.set(false);
    }
  }
}
