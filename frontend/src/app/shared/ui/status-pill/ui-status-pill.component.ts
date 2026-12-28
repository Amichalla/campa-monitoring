import { Component, computed, input } from '@angular/core';

const LABELS: Record<string, string> = {
  NOT_ASSIGNED: 'Not Assigned',
  ASSIGNED: 'Assigned',
  NOT_INITIATED: 'Not Initiated',
  INITIATED: 'Initiated',
  IN_PROGRESS: 'Field Monitoring in Progress',
  ONLINE_SUBMITTED: 'Online Data Submitted',
  MID_TERM_UPLOADED: 'Half-yearly Report Uploaded',
  MID_TERM_RETURNED: 'Half-yearly Report Returned',
  MID_TERM_APPROVED: 'Half-yearly Report Approved',
  FINAL_UPLOADED: 'Final Report Uploaded',
  FINAL_RETURNED: 'Final Report Returned',
  FINAL_APPROVED: 'Final Report Approved',
  CLOSED: 'Closed',
  DRAFT: 'Draft',
  COMPLETED: 'Completed',
  UNABLE_TO_VISIT: 'Unable to Visit',
  PENDING_SYNC: 'Pending Sync',
  SYNCING: 'Syncing',
  SYNCED: 'Synced',
  SYNC_FAILED: 'Sync Failed',
  UPLOADED: 'Under State Review',
  RETURNED: 'Returned',
  APPROVED: 'Approved',
  ACTIVE: 'Active',
  ONGOING: 'Ongoing',
};

const TONES: Record<string, string> = {
  ASSIGNED: 'grey', NOT_INITIATED: 'grey', NOT_ASSIGNED: 'grey', DRAFT: 'grey', PENDING_SYNC: 'grey',
  INITIATED: 'blue', IN_PROGRESS: 'blue', ACTIVE: 'blue', ONGOING: 'blue', SYNCING: 'blue', UPLOADED: 'amber',
  MID_TERM_UPLOADED: 'amber', FINAL_UPLOADED: 'amber',
  ONLINE_SUBMITTED: 'green', MID_TERM_APPROVED: 'green', FINAL_APPROVED: 'green', CLOSED: 'green', COMPLETED: 'green',
  SYNCED: 'green', APPROVED: 'green',
  MID_TERM_RETURNED: 'red', FINAL_RETURNED: 'red', RETURNED: 'red', SYNC_FAILED: 'red', UNABLE_TO_VISIT: 'amber',
  // APO rule / sync / package engine
  PENDING: 'grey', RUNNING: 'blue', GENERATING: 'blue', FAILED: 'red', STALE: 'amber',
  VALID: 'green', EXCLUDED: 'red', ALREADY_IN_GROUP: 'grey', DUPLICATE_IN_OTHER_GROUP: 'amber',
  RESOLVED: 'green', PARTIAL: 'amber', UNRESOLVED: 'red', NEEDS_CATEGORY: 'amber', INACTIVE: 'grey',
  // Monitoring Entity / State contract lifecycle
  ENABLED: 'green', DISABLED: 'red', SUSPENDED: 'amber',
};

/** Status chip using the BRD status vocabulary (§8) and the design's pill colours. */
@Component({
  selector: 'app-ui-status-pill',
  templateUrl: './ui-status-pill.component.html',
  styleUrl: './ui-status-pill.component.scss',
})
export class UiStatusPillComponent {
  readonly status = input<string | null | undefined>('');
  /** Override the generated label. */
  readonly text = input<string | null>(null);

  readonly label = computed(() => this.text() || LABELS[this.status() || ''] || humanize(this.status() || ''));
  readonly tone = computed(() => TONES[this.status() || ''] || 'grey');
}

export function humanize(s: string): string {
  return s.toLowerCase().replace(/_/g, ' ').replace(/\b\w/g, (c) => c.toUpperCase());
}
