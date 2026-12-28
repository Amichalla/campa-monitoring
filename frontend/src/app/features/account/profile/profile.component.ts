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
  selector: 'app-profile',
  imports: [IconComponent, FormsModule, DatePipe],
  templateUrl: './profile.component.html',
  styleUrl: './profile.component.scss',
})
export class ProfileComponent implements OnInit {
  auth = inject(AuthService);
  push = inject(PushService);
  private api = inject(ApiService);
  private toast = inject(ToastService);
  busy = signal(false);
  pw = { oldPassword: '', newPassword: '', confirm: '' };

  ngOnInit() {
    this.auth.refreshMe();
    this.push.refreshState();
  }

  async enable() {
    this.busy.set(true);
    try {
      await this.push.enable();
      this.toast.ok('Notifications enabled');
    } catch (e: any) {
      this.toast.err(e?.message || errorMessage(e));
      this.push.refreshState();
    } finally {
      this.busy.set(false);
    }
  }

  async test() {
    await this.api.post('/api/push/test');
    this.toast.ok('Test sent — check your notifications');
  }

  async changePw() {
    try {
      await this.api.post('/api/auth/change-password', { oldPassword: this.pw.oldPassword, newPassword: this.pw.newPassword });
      this.toast.ok('Password updated');
      this.pw = { oldPassword: '', newPassword: '', confirm: '' };
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }
}
