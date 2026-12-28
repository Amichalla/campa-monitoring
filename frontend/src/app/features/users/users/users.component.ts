import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../../../core/services/api.service';
import { TeamWorkApi } from '../../../core/services/http/team-work.api';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { DialogService } from '../../../core/services/dialog.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { INDIAN_STATES, Role, User } from '../../../core/models/models';
import { DataTableComponent, Col } from '../../../shared/components/data-table/data-table.component';
import { IconComponent } from '../../../shared/components/icon/icon.component';

@Component({
  selector: 'app-users',
  imports: [IconComponent, FormsModule, DataTableComponent],
  templateUrl: './users.component.html',
  styleUrl: './users.component.scss',
})
export class UsersComponent implements OnInit {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private toast = inject(ToastService);
  private dialog = inject(DialogService);
  private teamWork = inject(TeamWorkApi);
  users = signal<User[]>([]);
  creatable = signal<{ value: Role; label: string }[]>([]);
  form = signal(false);
  busy = signal(false);
  states = INDIAN_STATES;
  f: any = {};

  cols: Col[] = [
    { key: 'fullName', label: 'Name' },
    { key: 'username', label: 'Username' },
    { key: 'roleLabel', label: 'Role' },
    { key: 'facilitatorName', label: 'Facilitator', hideMobile: true },
    { key: 'teamLeadName', label: 'Team Lead', hideMobile: true },
    { key: 'stateName', label: 'State', hideMobile: true },
    { key: 'divisionName', label: 'Division', hideMobile: true },
    { key: 'aadhaarMasked', label: 'Aadhaar', hideMobile: true },
    { key: 'source', label: 'Login', hideMobile: true },
    { key: 'active', label: 'Status', type: 'badge', value: (u) => (u.accessSuspended ? 'SUSPENDED' : u.active ? 'ACTIVE' : 'DISABLED') },
  ];

  facilitators = computed(() => this.users().filter((u) => u.role === 'FACILITATOR'));
  devices = signal<any[]>([]);

  deviceCols: Col[] = [
    { key: 'deviceUuid', label: 'Device UUID' },
    { key: 'userName', label: 'User' },
    { key: 'roleLabel', label: 'Role', hideMobile: true },
    { key: 'facilitatorName', label: 'Facilitator', hideMobile: true },
    { key: 'teamLeadName', label: 'Team Lead', hideMobile: true },
    { key: 'stateName', label: 'State' },
    { key: 'saveCount', label: 'Saves', type: 'number' },
    { key: 'submitCount', label: 'Submits', type: 'number', hideMobile: true },
    { key: 'lastSeenAt', label: 'Last save', type: 'date' },
    { key: 'userAgent', label: 'Browser / device', hideMobile: true },
  ];

  /** Facilitator -> State/UT -> Team Leads -> Field Enumerators (each facilitator keeps its own team per State/UT). */
  teamTree = computed(() => {
    const all = this.users();
    const facs = this.auth.has('FACILITATOR') ? [this.auth.user()!] : this.facilitators();
    return facs.map((fac) => {
      const members = all.filter((u) => u.facilitatorId === fac.id);
      const stateNames = [...new Set(members.map((m) => m.stateName || ''))].sort((a, b) => (a || '~').localeCompare(b || '~'));
      const states = stateNames.map((st) => {
        const inState = members.filter((m) => (m.stateName || '') === st);
        const tls = inState.filter((u) => u.role === 'TEAM_LEAD').map((tl) => ({ u: tl, gws: inState.filter((g) => g.role === 'GROUND_WORKER' && g.teamLeadId === tl.id) }));
        const assigned = new Set(tls.flatMap((t) => t.gws.map((g) => g.id)));
        const free = inState.filter((g) => g.role === 'GROUND_WORKER' && !assigned.has(g.id));
        return { state: st || 'State / UT not set', tls, free };
      });
      return { fac, states };
    }).filter((t) => t.states.length || this.auth.has('FACILITATOR'));
  });

  async ngOnInit() {
    await this.load();
    const r = await this.api.get<{ creatable: { value: Role; label: string }[] }>('/api/users/roles');
    this.creatable.set(r.creatable);
  }

  async load() {
    this.users.set(await this.api.get<User[]>('/api/users'));
    try {
      this.devices.set(await this.api.get<any[]>('/api/devices'));
    } catch {
      this.devices.set([]);
    }
  }

  isTeamRole(role?: Role | null) {
    return role === 'TEAM_LEAD' || role === 'GROUND_WORKER';
  }

  gwCount(tls: { gws: User[] }[]) {
    return tls.reduce((n, t) => n + t.gws.length, 0);
  }

  /** Team leads of the same facilitator and State/UT. */
  teamLeadsFor(facId?: number | null, state?: string | null) {
    const fid = this.auth.has('FACILITATOR') ? this.auth.user()!.id : facId;
    const st = (state || '').toLowerCase();
    return this.users().filter((u) => u.role === 'TEAM_LEAD' && u.facilitatorId === fid && !!st && (u.stateName || '').toLowerCase() === st);
  }

  canManage(u: User) {
    if (u.id === this.auth.user()?.id) return false;
    if (this.auth.has('NATIONAL_ADMIN')) return true;
    if (this.auth.has('FACILITATOR')) return u.facilitatorId === this.auth.user()?.id;
    if (this.auth.has('STATE_REVIEWER')) return u.role === 'DFO';
    return false;
  }

  startCreate() {
    this.f = { role: this.creatable()[0]?.value, facilitatorId: null, teamLeadId: null, stateName: this.auth.user()?.stateName ?? null, password: 'Welcome@' + Math.floor(1000 + Math.random() * 9000) };
    this.form.set(true);
  }

  /** Stage 5: Team Leads and Field Enumerators created by a Portal Facilitator need Aadhaar, photograph, email and mobile. */
  needsKyc() {
    return this.auth.has('FACILITATOR') && this.isTeamRole(this.f.role);
  }

  async uploadPhoto(files: FileList | null) {
    const file = files?.[0];
    if (!file) return;
    if (!file.type.startsWith('image/')) {
      this.toast.err('Select an image file for the photograph');
      return;
    }
    this.busy.set(true);
    try {
      const a = await this.api.upload(file, { caption: 'User photograph' });
      this.f.photoId = a.id;
      this.f.photoName = a.fileName;
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async create() {
    if (this.isTeamRole(this.f.role) && !this.f.stateName) {
      this.toast.err('Select the State / UT - each facilitator keeps its Team Leads and Field Enumerators State/UT-wise.');
      return;
    }
    if (this.needsKyc()) {
      const aadhaar = String(this.f.aadhaar ?? '').replace(/\D/g, '');
      if (!this.f.email || !this.f.mobile) return this.toast.err('Email and mobile number are required to send the login details');
      if (!/^[2-9]\d{11}$/.test(aadhaar)) return this.toast.err('Enter a valid 12-digit Aadhaar number');
      if (!this.f.photoId) return this.toast.err('Capture or upload a photograph');
      this.f.aadhaar = aadhaar;
    }
    this.busy.set(true);
    try {
      const { photoName, ...body } = this.f;
      const u = await this.api.post<User>('/api/users', body);
      this.toast.ok(`${u.roleLabel} ${u.fullName} created. Login details were sent by email and WhatsApp; share the password securely if delivery is not configured.`);
      this.form.set(false);
      await this.load();
    } catch (e) {
      this.toast.err(errorMessage(e));
    } finally {
      this.busy.set(false);
    }
  }

  async remove(u: User) {
    if (!(await this.dialog.confirm({ title: 'Delete user?', message: `${u.fullName} (${u.username}) will be removed permanently. Users with recorded work cannot be deleted - disable them instead.`, okText: 'Delete', kind: 'danger' }))) return;
    try {
      await this.api.delete(`/api/users/${u.id}`);
      this.toast.ok('User deleted');
      await this.load();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  canDelete(u: User) {
    if (!this.canManage(u)) return false;
    return this.auth.has('NATIONAL_ADMIN') || ['TEAM_LEAD', 'GROUND_WORKER', 'DFO'].includes(u.role);
  }

  async setRole(u: User, role: Role) {
    if (!(await this.dialog.confirm({ title: 'Change role?', message: `${u.fullName} will become ${role === 'TEAM_LEAD' ? 'Team Lead' : 'Field Enumerator'}.`, okText: 'Change role' }))) return;
    try {
      await this.api.put(`/api/users/${u.id}/role`, { role });
      this.toast.ok('Role updated');
      await this.load();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async assignTl(u: User, teamLeadId: number | null) {
    try {
      await this.api.put(`/api/users/${u.id}/team-lead`, { teamLeadId });
      this.toast.ok('Team lead updated');
      await this.load();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async setState(u: User, stateName: string | null) {
    if (!stateName || stateName === u.stateName) return;
    try {
      await this.api.put(`/api/users/${u.id}`, { stateName });
      this.toast.ok(`${u.fullName} moved to ${stateName}`);
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
    await this.load();
  }

  async toggleActive(u: User) {
    // Field Enumerators are blocked with a reason so their pending works can be reassigned (Team Work page).
    if (u.role === 'GROUND_WORKER') {
      if (u.active) {
        const reason = await this.dialog.prompt(
          { title: `Block ${u.fullName}?`, message: 'Pending works stay on record; the Team Lead can reassign them in Team Work & Reassignment.', kind: 'danger', okText: 'Block' },
          { label: 'Reason for blocking', multiline: true, required: true, validate: (v) => (v.trim().length < 5 ? 'Enter at least 5 characters' : null) },
        );
        if (!reason) return;
        try {
          await this.teamWork.block(u.id, reason.trim());
          this.toast.ok(`${u.fullName} blocked`);
          await this.load();
        } catch (e) {
          this.toast.err(errorMessage(e));
        }
        return;
      }
      try {
        const r = await this.teamWork.unblock(u.id);
        this.toast.ok(`${u.fullName} re-enabled` + (r.works ? ` - ${r.works} work(s) distributed` : ''));
        await this.load();
      } catch (e) {
        this.toast.err(errorMessage(e));
      }
      return;
    }
    try {
      await this.api.put(`/api/users/${u.id}`, { active: !u.active });
      await this.load();
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }

  async resetPw(u: User) {
    const p = await this.dialog.prompt({ title: 'Reset password', message: `Set a new password for ${u.fullName}.`, okText: 'Reset password' },
      { label: 'New password', type: 'password', required: true, validate: (v) => (v.length < 8 ? 'Password must be at least 8 characters' : null) });
    if (!p) return;
    try {
      await this.api.put(`/api/users/${u.id}`, { password: p });
      this.toast.ok('Password reset');
    } catch (e) {
      this.toast.err(errorMessage(e));
    }
  }
}
