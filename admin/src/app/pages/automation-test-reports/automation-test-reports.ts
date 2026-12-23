import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';
import { Skeleton } from '../../shared/skeleton/skeleton';
import { AutomationService } from '../../core/automation/automation.service';
import {
  AutomationJobResponse,
  AutomationReport,
} from '../../core/automation/automation.models';
import { automationErrorMessage } from '../../core/automation/automation-error';
import {
  AutomationStatusTone,
  orDash,
  parseJobId,
  statusLabel,
  statusTone,
} from '../../core/automation/automation-format';
import { formatDateTime } from '../../shared/format/format.util';
import { isUnauthorized } from '../../core/http/problem-detail';
import { ToastService } from '../../core/toast/toast.service';

const PAGE_SIZES = [10, 20, 50];
const DEFAULT_PAGE_SIZE = 10;

interface ReportRow {
  id: string;
  description: string;
  statusLabel: string;
  statusTone: AutomationStatusTone;
  createdLabel: string;
  completedLabel: string;
  screenshotCount: number;
}

@Component({
  selector: 'app-automation-test-reports',
  imports: [DashboardShell, RouterLink, Skeleton],
  templateUrl: './automation-test-reports.html',
  styleUrl: './automation-test-reports.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AutomationTestReports {
  private readonly automationService = inject(AutomationService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private jobSession = 0;
  private reportsSession = 0;
  private pendingReportsToast: string | null = null;

  protected readonly pageSizes = PAGE_SIZES;
  protected readonly jobId = signal<number | null>(null);
  protected readonly job = signal<AutomationJobResponse | null>(null);
  protected readonly jobLoading = signal(false);
  protected readonly jobError = signal<string | null>(null);

  protected readonly reports = signal<AutomationReport[]>([]);
  protected readonly page = signal(0);
  protected readonly size = signal(DEFAULT_PAGE_SIZE);
  protected readonly totalElements = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly reportsLoading = signal(false);
  protected readonly reportsError = signal<string | null>(null);

  protected readonly jobName = computed(() => orDash(this.job()?.name));
  protected readonly jobDescription = computed(() => orDash(this.job()?.description));
  protected readonly jobScenario = computed(() => orDash(this.job()?.clazzJndi));
  protected readonly jobExpression = computed(() => orDash(this.job()?.expression));
  protected readonly jobStatusLabel = computed(() => statusLabel(this.job()?.status));
  protected readonly jobStatusTone = computed<AutomationStatusTone>(() =>
    statusTone(this.job()?.status),
  );

  protected readonly rows = computed<ReportRow[]>(() =>
    this.reports().map((report) => ({
      id: report.id,
      description: orDash(report.description),
      statusLabel: statusLabel(report.status),
      statusTone: statusTone(report.status),
      createdLabel: formatDateTime(report.created),
      completedLabel: formatDateTime(report.completed),
      screenshotCount: report.screenshotCount ?? 0,
    })),
  );

  protected readonly skeletonRows = computed(() =>
    Array.from({ length: this.size() }, (_, index) => index),
  );

  constructor() {
    this.route.paramMap
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((params) => this.onRouteChange(params.get('jobId')));
  }

  protected retryJob(): void {
    const id = this.jobId();
    if (id === null) return;
    this.loadJob(id);
    this.loadReports(id, this.page());
  }

  protected retryReports(): void {
    const id = this.jobId();
    if (id === null || this.jobError() !== null) return;
    this.loadReports(id, this.page());
  }

  protected onSizeChange(event: Event): void {
    const value = Number((event.target as HTMLSelectElement).value);
    if (!this.pageSizes.includes(value)) return;
    this.size.set(value);
    this.page.set(0);
    const id = this.jobId();
    if (id === null || this.jobError() !== null) return;
    this.loadReports(id, 0);
  }

  protected prevPage(): void {
    const id = this.jobId();
    if (id === null || this.page() <= 0) return;
    this.loadReports(id, this.page() - 1);
  }

  protected nextPage(): void {
    const id = this.jobId();
    if (id === null || this.page() >= this.totalPages() - 1) return;
    this.loadReports(id, this.page() + 1);
  }

  protected onRowKeydown(event: KeyboardEvent, id: string): void {
    if (event.target !== event.currentTarget) return;
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      this.openReport(id);
    }
  }

  protected openReport(id: string): void {
    const jobId = this.jobId();
    if (jobId === null) return;
    void this.router.navigate(['/automation/tests', jobId, 'reports', id]);
  }

  private onRouteChange(rawJobId: string | null): void {
    this.jobSession += 1;
    this.reportsSession += 1;
    this.pendingReportsToast = null;
    const id = parseJobId(rawJobId);
    this.jobId.set(id);
    this.job.set(null);
    this.jobLoading.set(false);
    this.jobError.set(null);
    this.reports.set([]);
    this.page.set(0);
    this.size.set(DEFAULT_PAGE_SIZE);
    this.totalElements.set(0);
    this.totalPages.set(0);
    this.reportsLoading.set(false);
    this.reportsError.set(null);

    if (id === null) {
      this.jobError.set('Test not found.');
      return;
    }
    this.loadJob(id);
    this.loadReports(id, 0);
  }

  private loadJob(id: number): void {
    const session = ++this.jobSession;
    this.jobLoading.set(true);
    this.jobError.set(null);
    this.automationService
      .getJob(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (job) => {
          if (session !== this.jobSession) return;
          this.job.set(job);
          this.jobLoading.set(false);
          this.flushPendingReportsToast();
        },
        error: (error: unknown) => {
          if (session !== this.jobSession) return;
          this.jobLoading.set(false);
          this.job.set(null);
          this.jobError.set(automationErrorMessage(error, 'Could not load automation test.'));
          this.pendingReportsToast = null;
          this.reportsSession += 1;
          this.reportsLoading.set(false);
          this.reportsError.set(null);
          this.reports.set([]);
          this.totalElements.set(0);
          this.totalPages.set(0);
          if (isUnauthorized(error)) return;
          this.toast.error(
            automationErrorMessage(
              error,
              'Could not load automation test. Please try again.',
            ),
          );
        },
      });
  }

  private loadReports(id: number, page: number): void {
    const session = ++this.reportsSession;
    this.reportsLoading.set(true);
    this.reportsError.set(null);
    this.reports.set([]);
    this.page.set(page);
    this.totalElements.set(0);
    this.totalPages.set(0);
    this.automationService
      .getJobReports(id, page, this.size())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (response) => {
          if (session !== this.reportsSession) return;
          this.reports.set(response.content ?? []);
          this.totalElements.set(response.totalElements ?? 0);
          this.totalPages.set(response.totalPages ?? 0);
          this.reportsLoading.set(false);
          this.flushPendingReportsToast();
        },
        error: (error: unknown) => {
          if (session !== this.reportsSession) return;
          this.reportsLoading.set(false);
          this.reportsError.set(automationErrorMessage(error, 'Could not load reports.'));
          if (this.jobError() !== null) return;
          if (isUnauthorized(error)) return;
          const toastMessage = automationErrorMessage(
            error,
            'Could not load reports. Please try again.',
          );
          if (this.jobLoading()) {
            this.pendingReportsToast = toastMessage;
          } else {
            this.toast.error(toastMessage);
          }
        },
      });
  }

  private flushPendingReportsToast(): void {
    const message = this.pendingReportsToast;
    if (!message) return;
    this.pendingReportsToast = null;
    if (this.reportsError() !== null) {
      this.toast.error(message);
    }
  }
}
