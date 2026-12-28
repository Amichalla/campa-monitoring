import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { AssignmentApi } from '../../../core/services/http/assignment.api';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { FieldSession, GeoPoint } from '../../../core/models/assignment.models';
import { IconComponent } from '../../../shared/components/icon/icon.component';

/** Field-day Session Start / End with GPS for Team Leads and Field Enumerators (process flow Stage 7). */
@Component({
  selector: 'app-field-session',
  imports: [DatePipe, IconComponent],
  template: `
    <section class="fs" [class.live]="!!session()">
      <div class="info">
        <app-icon [name]="session() ? 'play' : 'pin'" [size]="20" />
        @if (session(); as s) {
          <div>
            <b>Field session in progress</b>
            <small>Started {{ s.startedAt | date: 'dd MMM, HH:mm' }} · {{ elapsed() }} · {{ s.formsSubmitted }} form(s) submitted</small>
          </div>
        } @else {
          <div>
            <b>Start your field session</b>
            <small>Your GPS location is recorded at session start and end.</small>
          </div>
        }
      </div>
      @if (session()) {
        <button class="btn danger" [disabled]="busy()" (click)="end()"><app-icon name="square" [size]="15" /> End session</button>
      } @else {
        <button class="btn primary" [disabled]="busy() || loading()" (click)="start()"><app-icon name="play" [size]="15" /> Start session</button>
      }
    </section>
  `,
  styles: `
    .fs { display: flex; align-items: center; justify-content: space-between; gap: 1rem; flex-wrap: wrap; padding: .8rem 1rem; margin-bottom: 1rem;
      border: 1px solid var(--line); border-left: 4px solid var(--muted); border-radius: var(--radius); background: var(--card); }
    .fs.live { border-left-color: var(--brand); }
    .info { display: flex; align-items: center; gap: .75rem; }
    .info small { display: block; color: var(--muted); }
  `,
})
export class FieldSessionComponent implements OnInit, OnDestroy {
  private api = inject(AssignmentApi);
  private toast = inject(ToastService);

  session = signal<FieldSession | null>(null);
  busy = signal(false);
  loading = signal(true);
  private now = signal(Date.now());
  private timer?: ReturnType<typeof setInterval>;

  elapsed = computed(() => {
    const s = this.session();
    if (!s) return '';
    const mins = Math.max(0, Math.floor((this.now() - new Date(s.startedAt).getTime()) / 60000));
    return `${Math.floor(mins / 60)}h ${mins % 60}m`;
  });

  async ngOnInit() {
    this.timer = setInterval(() => this.now.set(Date.now()), 60000);
    try {
      const r = await this.api.currentSession();
      this.session.set(r.active ? r.session ?? null : null);
    } catch {
      this.session.set(null);
    } finally {
      this.loading.set(false);
    }
  }

  ngOnDestroy() {
    clearInterval(this.timer);
  }

  async start() {
    await this.run(async () => {
      this.session.set(await this.api.startSession(await this.position()));
      this.now.set(Date.now());
      this.toast.ok('Session started');
    });
  }

  async end() {
    await this.run(async () => {
      const s = await this.api.endSession(await this.position());
      this.session.set(null);
      this.toast.ok(`Session ended - ${s.formsSubmitted} form(s) submitted`);
    });
  }

  private async run(fn: () => Promise<void>) {
    this.busy.set(true);
    try {
      await fn();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  /** Current GPS fix; the session is still recorded without one when location is denied or unavailable. */
  private position(): Promise<GeoPoint> {
    return new Promise((resolve) => {
      if (!('geolocation' in navigator)) return resolve({});
      navigator.geolocation.getCurrentPosition(
        (p) => resolve({ latitude: p.coords.latitude, longitude: p.coords.longitude, accuracy: p.coords.accuracy }),
        () => {
          this.toast.err('Location unavailable - the session is recorded without GPS');
          resolve({});
        },
        { enableHighAccuracy: true, timeout: 15000, maximumAge: 30000 },
      );
    });
  }
}
