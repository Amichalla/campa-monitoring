import { Component, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService, currentPosition } from '../../../core/services/api.service';
import { AuthService } from '../../../core/services/auth.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorMessage } from '../../../core/interceptors/auth.interceptor';
import { FormField } from '../../../core/models/models';
import { IconComponent } from '../icon/icon.component';
import { IntervalPoint, IntervalValue, formatM, intervalFor, intervalPoints, toNum } from '../../utils/form-math';

/**
 * "Regular interval photographs": the total length (own input or a linked number field) decides how many
 * geo-tagged camera photos are needed - one at the start, every N metres and at the end.
 */
@Component({
  selector: 'app-interval-photo',
  imports: [IconComponent, FormsModule],
  templateUrl: './interval-photo.component.html',
  styleUrl: './interval-photo.component.scss',
})
export class IntervalPhotoComponent {
  private api = inject(ApiService);
  private auth = inject(AuthService);
  private toast = inject(ToastService);

  field = input.required<FormField>();
  value = input<IntervalValue | null | undefined>(null);
  /** Length from the linked field (when field.lengthKey is set). */
  linkedLength = input<number | null>(null);
  readonly = input(false);
  valueChange = output<IntervalValue>();
  busyAt = signal<number | null>(null);
  formatM = formatM;

  length = computed(() => (this.field().lengthKey ? this.linkedLength() : toNum(this.value()?.lengthM)));
  every = computed(() => {
    const l = this.length();
    return l != null && l > 0 ? intervalFor(this.field(), l) : null;
  });
  points = computed(() => intervalPoints(this.field(), this.length()));
  shots = computed(() => this.value()?.points ?? []);
  done = computed(() => this.points().filter((p) => !!this.shotAt(p)?.fileId).length);
  /** Photos taken for chainages that are no longer needed (length changed). */
  stale = computed(() => this.shots().filter((s) => !this.points().some((p) => Math.abs(p - s.atM) < 0.01)));

  shotAt(p: number): IntervalPoint | undefined {
    return this.shots().find((s) => Math.abs(s.atM - p) < 0.01);
  }

  label(p: number, i: number) {
    const n = this.points().length;
    return `${formatM(p)}${i === 0 ? ' (start)' : i === n - 1 ? ' (end)' : ''}`;
  }

  url(id: number) {
    return this.auth.fileUrl(id);
  }

  setLength(v: any) {
    this.valueChange.emit({ lengthM: toNum(v), points: this.shots() });
  }

  async picked(ev: Event, atM: number) {
    const inp = ev.target as HTMLInputElement;
    const file = inp.files?.[0];
    inp.value = '';
    if (!file) return;
    this.busyAt.set(atM);
    try {
      const pos = await currentPosition(8000);
      const a = await this.api.upload(file, { latitude: pos?.lat, longitude: pos?.lng, publicFile: false });
      const shot: IntervalPoint = {
        atM, fileId: a.id, fileName: a.fileName, contentType: a.contentType,
        latitude: a.latitude ?? pos?.lat ?? null, longitude: a.longitude ?? pos?.lng ?? null, capturedAt: a.capturedAt,
      };
      const rest = this.shots().filter((s) => Math.abs(s.atM - atM) >= 0.01);
      this.valueChange.emit({ lengthM: this.value()?.lengthM ?? null, points: [...rest, shot].sort((x, y) => x.atM - y.atM) });
    } catch (e) {
      this.toast.err('Upload failed: ' + errorMessage(e));
    } finally {
      this.busyAt.set(null);
    }
  }

  remove(atM: number) {
    this.valueChange.emit({ lengthM: this.value()?.lengthM ?? null, points: this.shots().filter((s) => Math.abs(s.atM - atM) >= 0.01) });
  }

  dropStale() {
    this.valueChange.emit({
      lengthM: this.value()?.lengthM ?? null,
      points: this.shots().filter((s) => this.points().some((p) => Math.abs(p - s.atM) < 0.01)),
    });
  }
}
