import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  AutomationJobResponse,
  AutomationPage,
  AutomationReport,
  AutomationScreenshot,
  CreateAutomationJobRequest,
} from './automation.models';

@Injectable({ providedIn: 'root' })
export class AutomationService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `http://localhost:8080/api/automation`;

  getScenarios(): Observable<string[]> {
    return this.http.get<string[]>(`${this.baseUrl}/scenarios`);
  }

  createJob(body: CreateAutomationJobRequest): Observable<AutomationJobResponse> {
    return this.http.post<AutomationJobResponse>(`${this.baseUrl}/jobs`, body);
  }

  getJobs(page: number, size: number): Observable<AutomationPage<AutomationJobResponse>> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http.get<AutomationPage<AutomationJobResponse>>(`${this.baseUrl}/jobs`, { params });
  }

  getJob(id: number): Observable<AutomationJobResponse> {
    return this.http.get<AutomationJobResponse>(`${this.baseUrl}/jobs/${id}`);
  }

  getJobReports(
    id: number,
    page: number,
    size: number,
  ): Observable<AutomationPage<AutomationReport>> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http.get<AutomationPage<AutomationReport>>(`${this.baseUrl}/jobs/${id}/reports`, {
      params,
    });
  }

  getReports(page: number, size: number): Observable<AutomationPage<AutomationReport>> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http.get<AutomationPage<AutomationReport>>(`${this.baseUrl}/reports`, {
      params,
    });
  }

  getReport(id: string): Observable<AutomationReport> {
    return this.http.get<AutomationReport>(`${this.baseUrl}/reports/${encodeURIComponent(id)}`);
  }

  getReportScreenshots(
    id: string,
    page: number,
    size: number,
  ): Observable<AutomationPage<AutomationScreenshot>> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http.get<AutomationPage<AutomationScreenshot>>(
      `${this.baseUrl}/reports/${encodeURIComponent(id)}/screenshots`,
      { params },
    );
  }

  getScreenshotImage(id: string, index: number): Observable<Blob> {
    return this.http.get(
      `${this.baseUrl}/reports/${encodeURIComponent(id)}/images/${index}`,
      { responseType: 'blob' },
    );
  }
}
