import { Component, OnInit, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { ToastsComponent } from './shared/components/toasts/toasts.component';
import { DialogComponent } from './shared/components/dialog/dialog.component';
import { PushService } from './core/services/push.service';
import { AuthService } from './core/services/auth.service';
import { OfflineSyncComponent } from './shared/components/offline-sync/offline-sync.component';
import { ThemeService } from './core/i18n/theme.service';
import { I18nService } from './core/i18n/i18n.service';
import { SelectPopupService } from './core/services/select-popup.service';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, ToastsComponent, DialogComponent, OfflineSyncComponent],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App implements OnInit {
  private push = inject(PushService);
  private auth = inject(AuthService);
  // Eagerly applied so the login page also honours theme and language.
  private theme = inject(ThemeService);
  private i18n = inject(I18nService);
  private selects = inject(SelectPopupService);

  ngOnInit() {
    this.selects.init();
    this.push.init();
    if (this.auth.loggedIn()) {
      this.auth.refreshMe();
      this.push.resync();
    }
  }
}
