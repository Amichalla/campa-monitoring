import { Injectable, inject } from '@angular/core';
import { ApiService } from '../api.service';
import {
  CompletenessDto, OtpSentDto, PackageDetailDto, PackageDto, ReportDto, ReportType, ScheduleDto,
  ScheduleOptions, ScheduleRequest, SiteDto,
} from '../../models/monitoring.models';

/** Typed client for the BRD post-login workflow: selection schedules, packages, sites and formal reports. */
@Injectable({ providedIn: 'root' })
export class MonitoringApi {
  private api = inject(ApiService);
  private readonly base = '/api/monitoring';

  // Selection schedules (National Authority)
  schedules(): Promise<ScheduleDto[]> {
    return this.api.get(`${this.base}/schedules`);
  }
  scheduleOptions(): Promise<ScheduleOptions> {
    return this.api.get(`${this.base}/schedules/options`);
  }
  schedule(id: number): Promise<ScheduleDto> {
    return this.api.get(`${this.base}/schedules/${id}`);
  }
  createSchedule(body: ScheduleRequest): Promise<ScheduleDto> {
    return this.api.post(`${this.base}/schedules`, body);
  }
  updateSchedule(id: number, body: ScheduleRequest): Promise<ScheduleDto> {
    return this.api.put(`${this.base}/schedules/${id}`, body);
  }
  deleteSchedule(id: number): Promise<void> {
    return this.api.delete(`${this.base}/schedules/${id}`);
  }
  runSchedule(id: number): Promise<ScheduleDto> {
    return this.api.post(`${this.base}/schedules/${id}/run`);
  }

  // Packages
  packages(): Promise<PackageDto[]> {
    return this.api.get(`${this.base}/packages`);
  }
  package(id: number): Promise<PackageDetailDto> {
    return this.api.get(`${this.base}/packages/${id}`);
  }
  initiate(id: number): Promise<PackageDto> {
    return this.api.post(`${this.base}/packages/${id}/initiate`, { confirmed: true });
  }
  distribute(id: number): Promise<PackageDto> {
    return this.api.post(`${this.base}/packages/${id}/distribute`);
  }
  completeness(id: number): Promise<CompletenessDto> {
    return this.api.get(`${this.base}/packages/${id}/completeness`);
  }
  requestOtp(id: number): Promise<OtpSentDto> {
    return this.api.post(`${this.base}/packages/${id}/otp`);
  }
  submit(id: number, otp: string): Promise<PackageDetailDto> {
    return this.api.post(`${this.base}/packages/${id}/submit`, { otp });
  }

  // Sites
  /** Opens (or resumes) the inspection form of a site, or of one of its APO activities. */
  openForm(siteId: number, siteActivityId?: number | null): Promise<{ inspectionId: number }> {
    return this.api.post(`${this.base}/sites/${siteId}/form`, siteActivityId ? { siteActivityId } : {});
  }
  unableToVisit(siteId: number, reason: string, evidenceIds: number[]): Promise<SiteDto> {
    return this.api.post(`${this.base}/sites/${siteId}/unable-to-visit`, { reason, evidenceIds });
  }
  evidence(siteId: number, status: 'VALID' | 'OUTSIDE_BOUNDARY' | 'REJECTED', reason?: string): Promise<SiteDto> {
    return this.api.put(`${this.base}/sites/${siteId}/evidence`, { status, reason });
  }

  reviewForm(inspectionId: number, action: 'APPROVE' | 'RETURN', comment?: string): Promise<unknown> {
    return this.api.post(`/api/inspections/${inspectionId}/review`, { action, comment: comment ?? '' });
  }

  // Formal reports
  uploadReport(packageId: number, type: ReportType, attachmentId: number): Promise<ReportDto> {
    return this.api.post(`${this.base}/packages/${packageId}/reports`, { type, attachmentId });
  }
  approveReport(reportId: number, remarks?: string): Promise<ReportDto> {
    return this.api.post(`${this.base}/reports/${reportId}/review`, { action: 'APPROVE', remarks, confirmed: true });
  }
  returnReport(reportId: number, remarks: string): Promise<ReportDto> {
    return this.api.post(`${this.base}/reports/${reportId}/review`, { action: 'RETURN', remarks });
  }
  approvedReports(): Promise<ReportDto[]> {
    return this.api.get(`${this.base}/reports/approved`);
  }
  downloadReport(r: ReportDto): Promise<void> {
    return this.api.download(`/api/files/${r.attachmentId}`, r.fileName || `report-${r.id}.pdf`);
  }
}
