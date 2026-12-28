import { Component, effect, inject, signal, untracked } from '@angular/core';
import { DatePipe } from '@angular/common';
import { Router } from '@angular/router';
import { OfflineSyncService } from '../../../core/offline/offline-sync.service';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { I18nService, TranslatePipe } from '../../../core/i18n/i18n.service';
import { UiModalComponent } from '../../ui/modal/ui-modal.component';
import { IconComponent } from '../icon/icon.component';

/**
 * Global offline-sync UX: announces connectivity changes, reports sync results and,
 * when queued data cannot be sent because the session expired, asks the user to sign in.
 */
@Component({
  selector: 'app-offline-sync',
  imports: [DatePipe, TranslatePipe, UiModalComponent, IconComponent],
  template: `
    <app-ui-modal [open]="prompt()" [heading]="'Sign in to sync offline data' | t" icon="cloud-upload" tone="warn" (closed)="later()">
      <p>{{ 'You are back online. {n} form(s) captured offline are waiting. Sign in again to send them.' | t: { n: sync.pending() } }}</p>
      <ul class="q">
        @for (it of sync.items().slice(0, 6); track it.key) {
          <li><app-icon name="file-text" [size]="15" /> <span>{{ it.title }}</span> <small>{{ it.createdAt | date: 'dd MMM, HH:mm' }}</small></li>
        }
      </ul>
      <div modalFooter>
        <button type="button" class="btn" (click)="later()">{{ 'Later' | t }}</button>
        <button type="button" class="btn primary" (click)="signIn()"><app-icon name="login" [size]="16" /> {{ 'Sign in & sync' | t }}</button>
      </div>
    </app-ui-modal>
    <div class="sr" aria-live="polite">{{ live() }}</div>
  `,
  styles: [`
    .q { list-style: none; padding: 0; margin: .6rem 0 0; display: grid; gap: .3rem; }
    .q li { display: flex; gap: .45rem; align-items: center; padding: .4rem .55rem; border: 1px solid var(--line); border-radius: 6px; background: var(--band); }
    .q li span { flex: 1; } .q small { color: var(--muted); }
    .sr { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); }
  `],
})
export class OfflineSyncComponent {
  readonly sync = inject(OfflineSyncService);
  private auth = inject(AuthService);
  private router = inject(Router);
  private toast = inject(ToastService);
  private i18n = inject(I18nService);

  readonly live = signal('');
  readonly snoozed = signal(false);
  readonly prompt = signal(false);

  constructor() {
    this.sync.start();
    let first = true;
    effect(() => {
      const on = this.sync.online();
      if (first) {
        first = false;
        return;
      }
      untracked(() => {
        const msg = on ? this.i18n.t('Back online') : this.i18n.t('Offline');
        this.live.set(msg);
        const n = this.sync.pending();
        this.toast.show(on && n ? `${msg} · ${n} ${this.i18n.t('pending sync')}` : msg, on ? 'ok' : 'info');
      });
    });
    effect(() => {
      const r = this.sync.lastResult();
      if (!r) return;
      untracked(() => {
        if (r.ok) this.toast.ok(this.i18n.t('{n} offline form(s) synced', { n: r.ok }));
        if (r.failed) this.toast.err(`${r.failed} offline item(s) could not be synced: ${this.sync.items().find((i) => i.lastError)?.lastError ?? ''}`);
      });
    });
    effect(() => {
      const show = this.sync.needLogin() && this.sync.pending() > 0 && this.sync.online() && !this.snoozed();
      untracked(() => this.prompt.set(show && !this.router.url.startsWith('/login')));
    });
  }

  later() {
    this.prompt.set(false);
    this.snoozed.set(true);
    setTimeout(() => this.snoozed.set(false), 10 * 60000);
  }

  signIn() {
    this.prompt.set(false);
    this.auth.logout();
  }
}
