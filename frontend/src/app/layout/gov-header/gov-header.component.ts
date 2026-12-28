import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { AuthService } from '../../core/services/auth.service';
import { CHRONICLE_URL } from '../../core/config/app-links';
import { IconComponent } from '../../shared/components/icon/icon.component';

/** Government-of-India style masthead: Prakriti logo · National Emblem + authority name · National CAMPA logo, with a green nav bar. */
@Component({
  selector: 'app-gov-header',
  imports: [RouterLink, RouterLinkActive, IconComponent],
  templateUrl: './gov-header.component.html',
  styleUrl: './gov-header.component.scss',
})
export class GovHeaderComponent {
  private auth = inject(AuthService);
  readonly chronicleUrl = CHRONICLE_URL;
  loggedIn = computed(() => this.auth.loggedIn());
  open = signal(false);

  font(d: number) {
    const cur = parseFloat(getComputedStyle(document.documentElement).fontSize) || 16;
    const next = d === 0 ? 16 : Math.max(13, Math.min(20, cur + d));
    document.documentElement.style.fontSize = next + 'px';
  }
}
