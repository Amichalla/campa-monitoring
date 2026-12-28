import { Injectable, inject } from '@angular/core';
import { ApiService } from '../api.service';
import { LogFrameDefinition, LogFrameDto, LogFrameMeta, LogFrameRequest } from '../../models/logframe.models';

/** Compiled form schema returned by the preview endpoints (same shape as FormTemplate.schema). */
export interface CompiledForm {
  title?: string;
  sections: { id: string; title: string; description?: string; fields: any[] }[];
}

@Injectable({ providedIn: 'root' })
export class LogFrameApi {
  private api = inject(ApiService);
  private readonly base = '/api/logframes';

  list(): Promise<LogFrameDto[]> {
    return this.api.get(this.base);
  }
  meta(): Promise<LogFrameMeta> {
    return this.api.get(`${this.base}/meta`);
  }
  get(id: number): Promise<LogFrameDto> {
    return this.api.get(`${this.base}/${id}`);
  }
  create(body: LogFrameRequest): Promise<LogFrameDto> {
    return this.api.post(this.base, body);
  }
  update(id: number, body: LogFrameRequest): Promise<LogFrameDto> {
    return this.api.put(`${this.base}/${id}`, body);
  }
  remove(id: number): Promise<void> {
    return this.api.delete(`${this.base}/${id}`);
  }
  preview(id: number): Promise<CompiledForm> {
    return this.api.get(`${this.base}/${id}/preview`);
  }
  previewDraft(name: string, definition: LogFrameDefinition): Promise<CompiledForm> {
    return this.api.post(`${this.base}/preview`, { name, definition });
  }
  publish(id: number, activityId?: number | null): Promise<LogFrameDto> {
    return this.api.post(`${this.base}/${id}/publish`, { activityId: activityId ?? null });
  }
  seed(): Promise<{ created: number }> {
    return this.api.post(`${this.base}/seed`);
  }
}
