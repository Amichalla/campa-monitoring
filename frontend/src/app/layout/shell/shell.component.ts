import { Component, HostListener, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { NavigationCancel, NavigationEnd, NavigationError, NavigationStart, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { DatePipe } from '@angular/common';
import { AuthService } from '../../core/services/auth.service';
import { ApiService } from '../../core/services/api.service';
import { PushService } from '../../core/services/push.service';
import { AppNotification } from '../../core/models/models';
import { IconComponent } from '../../shared/components/icon/icon.component';
import { CHRONICLE_URL } from '../../core/config/app-links';
import { NavGroup, titleFor, visibleNav } from './nav.config';
import { PortalHeaderComponent } from '../portal-header/portal-header.component';
import { ThemeService } from '../../core/i18n/theme.service';
import { I18nService, TranslatePipe } from '../../core/i18n/i18n.service';
import { OfflineSyncService } from '../../core/offline/offline-sync.service';

const MINI_KEY = 'ui.sidebar';
const SHUT_KEY = 'ui.sidebar.shut';

/**
 * Application frame (DIBM/GIGW): Government strip (A- A A+, Hindi/English, light/dark, user menu) / portal masthead /
 * collapsible sidebar navigation + breadcrumb toolbar. On tablets and phones the sidebar becomes an off-canvas drawer.
 */
@Component({
  selector: 'app-shell',
  imports: [IconComponent, PortalHeaderComponent, RouterOutlet, RouterLink, RouterLinkActive, DatePipe, TranslatePipe],
  templateUrl: './shell.component.html',
  styleUrl: './shell.component.scss',
})
export class ShellComponent implements OnInit, OnDestroy {
  auth = inject(AuthService);
  push = inject(PushService);
  theme = inject(ThemeService);
  i18n = inject(I18nService);
  sync = inject(OfflineSyncService);
  private api = inject(ApiService);
  private router = inject(Router);
  readonly chronicleUrl = CHRONICLE_URL;
  readonly today = new Date();

  drawer = signal(false);
  mini = signal(localStorage.getItem(MINI_KEY) === 'mini');
  shut = signal<Set<string>>(new Set(JSON.parse(localStorage.getItem(SHUT_KEY) || '[]')));
  navigating = signal(false);
  userMenu = signal(false);
  bell = signal(false);
  items = signal<AppNotification[]>([]);
  unread = signal(0);
  url = signal(this.router.url);
  hintDismissed = signal(localStorage.getItem('ios.hint') === '1');

  nav = computed<NavGroup[]>(() => {
    this.auth.user();
    return visibleNav((...r) => this.auth.has(...r));
  });
  title = computed(() => titleFor(this.url(), this.nav()));
  crumbGroup = computed(() => {
    const g = this.nav().find((x) => this.groupActive(x));
    return g && g.id !== 'home' ? g.label : null;
  });
  initials = computed(() => (this.auth.user()?.fullName || '?').split(/\s+/).map((x) => x[0]).slice(0, 2).join('').toUpperCase());
  showIosHint = computed(() => this.push.isIos && !this.push.isStandalone && !this.hintDismissed());

  private timer: ReturnType<typeof setInterval> | undefined;

  ngOnInit() {
    this.auth.refreshMe();
    this.push.resync();
    this.loadN();
    this.timer = setInterval(() => this.loadN(), 60000);
    this.router.events.subscribe((e) => {
      if (e instanceof NavigationStart) this.navigating.set(true);
      else if (e instanceof NavigationCancel || e instanceof NavigationError) this.navigating.set(false);
      else if (e instanceof NavigationEnd) {
        this.navigating.set(false);
        this.url.set(e.urlAfterRedirects);
        this.closeAll();
        this.loadN();
      }
    });
  }

  ngOnDestroy() {
    clearInterval(this.timer);
  }

  /** Active state for a dropdown: any child route matches the current URL. */
  groupActive(g: NavGroup): boolean {
    const u = this.url();
    return !!g.children?.some((c) => u === c.path || u.startsWith(c.path + '/'));
  }

  isShut(id: string): boolean {
    return this.shut().has(id);
  }

  /** Sidebar accordion; collapsed groups are remembered per device. */
  toggleGroup(id: string) {
    if (this.mini()) return this.toggleMini();
    const s = new Set(this.shut());
    if (s.has(id)) s.delete(id);
    else s.add(id);
    this.shut.set(s);
    localStorage.setItem(SHUT_KEY, JSON.stringify([...s]));
  }

  toggleMini() {
    const m = !this.mini();
    this.mini.set(m);
    localStorage.setItem(MINI_KEY, m ? 'mini' : 'full');
    if (m) document.documentElement.setAttribute('data-sidebar', 'mini');
    else document.documentElement.removeAttribute('data-sidebar');
  }

  toggleUser(ev: Event) {
    ev.stopPropagation();
    this.bell.set(false);
    this.userMenu.set(!this.userMenu());
  }

  toggleBell(ev: Event) {
    ev.stopPropagation();
    this.userMenu.set(false);
    this.bell.set(!this.bell());
    if (this.bell()) this.loadN();
  }

  @HostListener('document:click')
  closeAll() {
    this.userMenu.set(false);
    this.bell.set(false);
    this.drawer.set(false);
  }

  @HostListener('document:keydown.escape')
  onEscape() {
    this.closeAll();
  }

  async loadN() {
    if (!this.auth.loggedIn()) return;
    try {
      const r = await this.api.get<{ items: AppNotification[]; unread: number }>('/api/notifications');
      this.items.set(r.items);
      this.unread.set(r.unread);
    } catch {
      /* offline */
    }
  }

  async openN(n: AppNotification) {
    this.bell.set(false);
    if (!n.read) await this.api.post(`/api/notifications/${n.id}/read`).catch(() => {});
    this.loadN();
    if (n.url) this.router.navigateByUrl(n.url);
  }

  async readAll() {
    await this.api.post('/api/notifications/read-all').catch(() => {});
    this.loadN();
  }

  dismissHint() {
    localStorage.setItem('ios.hint', '1');
    this.hintDismissed.set(true);
  }
}
