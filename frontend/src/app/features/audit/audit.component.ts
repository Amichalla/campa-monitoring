import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AssignmentApi } from '../../core/services/http/assignment.api';
import { AuthService } from '../../core/services/auth.service';
import { errorMessage } from '../../core/interceptors/auth.interceptor';
import { AuditEntry, OutboundMessage, auditActionLabel } from '../../core/models/assignment.models';
import { ROLE_LABELS } from '../../core/models/models';
import { UiEmptyStateComponent, UiPageBannerComponent, UiPanelComponent, UiStatusPillComponent } from '../../shared/ui';

/** Audit trail of every entity, contract and access action, plus the email/WhatsApp message log. */
@Component({
  selector: 'app-audit',
  imports: [DatePipe, FormsModule, UiPageBannerComponent, UiPanelComponent, UiEmptyStateComponent, UiStatusPillComponent],
  templateUrl: './audit.component.html',
  styleUrl: './audit.component.scss',
})
export class AuditComponent implements OnInit {
  private api = inject(AssignmentApi);
  auth = inject(AuthService);

  tab = signal<'audit' | 'messages'>('audit');
  rows = signal<AuditEntry[] | null>(null);
  messages = signal<OutboundMessage[] | null>(null);
  error = signal('');
  objectType = '';
  q = '';
  channel = signal<'' | 'EMAIL' | 'WHATSAPP'>('');
  actionLabel = auditActionLabel;
  roleLabels = ROLE_LABELS as Record<string, string>;

  filteredMessages = computed(() => (this.messages() ?? []).filter((m) => !this.channel() || m.channel === this.channel()));

  ngOnInit() {
    this.load();
  }

  async load() {
    this.error.set('');
    this.rows.set(null);
    try {
      this.rows.set(await this.api.audit({ objectType: this.objectType || undefined, q: this.q.trim() || undefined, limit: 500 }));
    } catch (e) {
      this.error.set(errorMessage(e));
      this.rows.set([]);
    }
  }

  async showMessages() {
    this.tab.set('messages');
    if (this.messages() !== null) return;
    try {
      this.messages.set(await this.api.messages(300));
    } catch (e) {
      this.error.set(errorMessage(e));
      this.messages.set([]);
    }
  }
}
