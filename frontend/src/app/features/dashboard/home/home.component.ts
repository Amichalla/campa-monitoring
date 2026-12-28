import { Component, computed, inject } from '@angular/core';
import { AuthService } from '../../../core/services/auth.service';
import { NATIONAL, TPME } from '../../../core/models/models';
import { NationalDashboardComponent } from '../national-dashboard/national-dashboard.component';
import { StateDashboardComponent } from '../state-dashboard/state-dashboard.component';
import { EntityDashboardComponent } from '../entity-dashboard/entity-dashboard.component';
import { DashboardComponent } from '../dashboard/dashboard.component';
import { FieldSessionComponent } from '../field-session/field-session.component';

export type DashboardKind = 'national' | 'state' | 'entity' | 'operations';

/** Picks the role dashboard from the FRS (National / State-UT / TPM&E); DFO keeps the inspection analytics dashboard. */
@Component({
  selector: 'app-home',
  imports: [NationalDashboardComponent, StateDashboardComponent, EntityDashboardComponent, DashboardComponent, FieldSessionComponent],
  templateUrl: './home.component.html',
})
export class HomeComponent {
  private auth = inject(AuthService);

  /** Team Leads and Field Enumerators start and end their field day here. */
  readonly fieldStaff = computed(() => this.auth.has('TEAM_LEAD', 'GROUND_WORKER'));

  readonly kind = computed<DashboardKind>(() => {
    const r = this.auth.role();
    if (!r) return 'operations';
    if (NATIONAL.includes(r)) return 'national';
    if (r === 'STATE_REVIEWER') return 'state';
    if (TPME.includes(r)) return 'entity';
    return 'operations';
  });
}
