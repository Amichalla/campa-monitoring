import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { DatePipe } from '@angular/common';
import { ApiService } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { PushService } from '../../../core/services/push.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { AppNotification } from '../../../core/models/models';
import { IconComponent } from '../../../shared/components/icon/icon.component';

@Component({
  selector: 'app-notifications',
  imports: [IconComponent, DatePipe, FormsModule],
  templateUrl: './notifications.component.html',
  styleUrl: './notifications.component.scss',
})
export class NotificationsComponent implements OnInit {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private router = inject(Router);
  private toast = inject(ToastService);
  items = signal<AppNotification[]>([]);
  unread = signal(0);
  bc = { title: '', body: '', url: '/dashboard' };

  ngOnInit() {
    this.load();
  }

  async load() {
    const r = await this.api.get<{ items: AppNotification[]; unread: number }>('/api/notifications');
    this.items.set(r.items);
    this.unread.set(r.unread);
  }

  async open(n: AppNotification) {
    if (!n.read) await this.api.post(`/api/notifications/${n.id}/read`).catch(() => {});
    if (n.url) this.router.navigateByUrl(n.url);
    else this.load();
  }

  async readAll() {
    await this.api.post('/api/notifications/read-all');
    this.load();
  }

  async del(n: AppNotification, ev: Event) {
    ev.stopPropagation();
    await this.api.delete(`/api/notifications/${n.id}`);
    this.load();
  }

  async broadcast() {
    try {
      await this.api.post('/api/push/broadcast', this.bc);
      this.toast.ok('Broadcast sent');
      this.bc = { title: '', body: '', url: '/dashboard' };
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }
}

