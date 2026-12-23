import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Subject, takeUntil } from 'rxjs';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';
import { Skeleton } from '../../shared/skeleton/skeleton';
import { AutomationService } from '../../core/automation/automation.service';
import {
  AutomationReport,
  AutomationScreenshot,
} from '../../core/automation/automation.models';
import { automationErrorMessage } from '../../core/automation/automation-error';
import {
  AutomationStatusTone,
  isFailedStatus,
  orDash,
  parseJobId,
  statusLabel,
  statusTone,
} from '../../core/automation/automation-format';
import { formatDateTime } from '../../shared/format/format.util';
import { isUnauthorized } from '../../core/http/problem-detail';
import { ToastService } from '../../core/toast/toast.service';

const SCREENSHOT_PAGE_SIZE = 12;
const REPORT_SKELETON_FIELDS = [0, 1, 2, 3, 4, 5];
const FLOW_SKELETON_CARDS = [0, 1, 2, 3, 4, 5];

type ImageState =
  | { status: 'loading' }
  | { status: 'ready'; url: string }
  | { status: 'error' };

interface ReportField {
  key: string;
  label: string;
  value: string;
  wide: boolean;
}

interface FlowItem {
  index: number;
  message: string;
  thumbnailUrl: string | null;
  imageFailed: boolean;
}

@Component({
  selector: 'app-automation-report-detail',
  imports: [DashboardShell, RouterLink, Skeleton],
  templateUrl: './automation-report-detail.html',
  styleUrl: './automation-report-detail.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AutomationReportDetail {
  private readonly automationService = inject(AutomationService);
  private readonly route = inject(ActivatedRoute);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly imageModal = viewChild<ElementRef<HTMLDialogElement>>('imageModal');
  private readonly pageClose$ = new Subject<void>();
  private readonly activeObjectUrls = new Map<number, string>();
  private routeSession = 0;
  private reportSession = 0;
  private screenshotSession = 0;

  protected readonly reportSkeletonFields = REPORT_SKELETON_FIELDS;
  protected readonly flowSkeletonCards = FLOW_SKELETON_CARDS;

  protected readonly jobId = signal<number | null>(null);
  protected readonly reportId = signal<string | null>(null);

  protected readonly report = signal<AutomationReport | null>(null);
  protected readonly reportLoading = signal(false);
  protected readonly reportError = signal<string | null>(null);

  protected readonly screenshots = signal<AutomationScreenshot[]>([]);
  protected readonly screenshotPage = signal(0);
  protected readonly screenshotsTotalPages = signal(0);
  protected readonly screenshotsTotalElements = signal(0);
  protected readonly screenshotsLoading = signal(false);
  protected readonly screenshotsError = signal<string | null>(null);
  protected readonly imageStates = signal<Record<number, ImageState>>({});
  protected readonly viewerPosition = signal<number | null>(null);

  protected readonly backLink = computed(() => {
    const jobId = this.jobId();
    return jobId !== null ? `/automation/tests/${jobId}` : '/automation/jobs';
  });

  protected readonly canRetryReport = computed(
    () => this.jobId() !== null && this.reportId() !== null,
  );

  protected readonly reportStatusTone = computed<AutomationStatusTone>(() =>
    statusTone(this.report()?.status),
  );

  protected readonly reportFields = computed<ReportField[]>(() => {
    const report = this.report();
    if (!report) return [];
    return [
      { key: 'name', label: 'Test name', value: orDash(report.name), wide: true },
      { key: 'status', label: 'Status', value: statusLabel(report.status), wide: false },
      { key: 'created', label: 'Created', value: formatDateTime(report.created), wide: false },
      {
        key: 'completed',
        label: 'Completed',
        value: formatDateTime(report.completed),
        wide: false,
      },
      {
        key: 'screenshots',
        label: 'Screenshots',
        value: String(report.screenshotCount ?? 0),
        wide: false,
      },
      {
        key: 'description',
        label: isFailedStatus(report.status) ? 'Failure message' : 'Description',
        value: orDash(report.description),
        wide: true,
      },
    ];
  });

  protected readonly flowItems = computed<FlowItem[]>(() => {
    const states = this.imageStates();
    return this.screenshots().map((screenshot) => {
      const state = states[screenshot.index];
      return {
        index: screenshot.index,
        message: orDash(screenshot.message),
        thumbnailUrl: state?.status === 'ready' ? state.url : null,
        imageFailed: state?.status === 'error',
      };
    });
  });

  protected readonly viewerScreenshot = computed<AutomationScreenshot | null>(() => {
    const position = this.viewerPosition();
    if (position === null) return null;
    return this.screenshots()[position] ?? null;
  });

  private readonly viewerImageState = computed<ImageState>(() => {
    const screenshot = this.viewerScreenshot();
    if (!screenshot) return { status: 'loading' };
    return this.imageStates()[screenshot.index] ?? { status: 'loading' };
  });

  protected readonly viewerImageUrl = computed<string | null>(() => {
    const state = this.viewerImageState();
    return state.status === 'ready' ? state.url : null;
  });

  protected readonly viewerFailed = computed(() => this.viewerImageState().status === 'error');

  protected readonly viewerCaption = computed(() => {
    const screenshot = this.viewerScreenshot();
    return orDash(screenshot?.message);
  });

  protected readonly viewerPositionNumber = computed(() => {
    const position = this.viewerPosition();
    return position === null ? 0 : position + 1;
  });

  protected readonly viewerCanPrev = computed(() => (this.viewerPosition() ?? 0) > 0);

  protected readonly viewerCanNext = computed(() => {
    const position = this.viewerPosition();
    return position !== null && position < this.screenshots().length - 1;
  });

  constructor() {
    this.route.paramMap
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((params) =>
        this.onRouteChange(params.get('jobId'), params.get('reportId')),
      );
    this.destroyRef.onDestroy(() => {
      this.routeSession += 1;
      this.reportSession += 1;
      this.screenshotSession += 1;
      this.pageClose$.next();
      this.pageClose$.complete();
      this.revokeObjectUrls();
    });
  }

  protected retryReport(): void {
    if (!this.canRetryReport()) return;
    const id = this.reportId();
    if (id === null) return;
    this.loadReport(id);
  }

  protected retryScreenshots(): void {
    if (this.reportId() === null) return;
    this.loadScreenshots(this.screenshotPage());
  }

  protected screenshotPrev(): void {
    if (this.screenshotPage() <= 0) return;
    this.loadScreenshots(this.screenshotPage() - 1);
  }

  protected screenshotNext(): void {
    if (this.screenshotPage() >= this.screenshotsTotalPages() - 1) return;
    this.loadScreenshots(this.screenshotPage() + 1);
  }

  protected openImageViewer(index: number): void {
    const position = this.screenshots().findIndex((shot) => shot.index === index);
    if (position < 0) return;
    this.viewerPosition.set(position);
    this.openImageDialog();
  }

  protected viewerPrev(): void {
    const position = this.viewerPosition();
    if (position === null || position <= 0) return;
    this.viewerPosition.set(position - 1);
  }

  protected viewerNext(): void {
    const position = this.viewerPosition();
    if (position === null || position >= this.screenshots().length - 1) return;
    this.viewerPosition.set(position + 1);
  }

  protected onImageDialogClose(): void {
    this.viewerPosition.set(null);
  }

  protected closeImageDialog(): void {
    const dialog = this.imageModal()?.nativeElement;
    if (dialog && dialog.open && typeof dialog.close === 'function') {
      dialog.close();
    }
    this.viewerPosition.set(null);
  }

  private onRouteChange(rawJobId: string | null, rawReportId: string | null): void {
    this.routeSession += 1;
    this.reportSession += 1;
    this.screenshotSession += 1;
    this.pageClose$.next();
    this.closeImageDialog();
    this.revokeObjectUrls();

    this.jobId.set(parseJobId(rawJobId));
    const trimmedReportId = (rawReportId ?? '').trim();
    const reportId = trimmedReportId.length > 0 ? trimmedReportId : null;
    this.reportId.set(reportId);

    this.report.set(null);
    this.reportLoading.set(false);
    this.reportError.set(null);
    this.screenshots.set([]);
    this.screenshotPage.set(0);
    this.screenshotsTotalPages.set(0);
    this.screenshotsTotalElements.set(0);
    this.screenshotsLoading.set(false);
    this.screenshotsError.set(null);
    this.imageStates.set({});

    if (this.jobId() === null || reportId === null) {
      this.reportError.set('Report not found.');
      return;
    }
    this.loadReport(reportId);
    this.loadScreenshots(0);
  }

  private loadReport(id: string): void {
    const routeSession = this.routeSession;
    const session = ++this.reportSession;
    this.reportLoading.set(true);
    this.reportError.set(null);
    this.automationService
      .getReport(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (report) => {
          if (routeSession !== this.routeSession || session !== this.reportSession) return;
          this.report.set(report);
          this.reportLoading.set(false);
        },
        error: (error: unknown) => {
          if (routeSession !== this.routeSession || session !== this.reportSession) return;
          this.reportLoading.set(false);
          this.report.set(null);
          this.reportError.set(
            automationErrorMessage(error, 'Could not load automation report.'),
          );
          if (isUnauthorized(error)) return;
          this.toast.error(
            automationErrorMessage(error, 'Could not load automation report. Please try again.'),
          );
        },
      });
  }

  private loadScreenshots(page: number): void {
    const id = this.reportId();
    if (id === null || this.jobId() === null) return;
    const routeSession = this.routeSession;
    const pageSession = ++this.screenshotSession;
    this.pageClose$.next();
    this.closeImageDialog();
    this.revokeObjectUrls();
    this.imageStates.set({});
    this.screenshots.set([]);
    this.screenshotPage.set(page);
    this.screenshotsLoading.set(true);
    this.screenshotsError.set(null);
    this.automationService
      .getReportScreenshots(id, page, SCREENSHOT_PAGE_SIZE)
      .pipe(takeUntil(this.pageClose$), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (response) => {
          if (
            routeSession !== this.routeSession ||
            pageSession !== this.screenshotSession
          ) {
            return;
          }
          const content = response.content ?? [];
          this.screenshots.set(content);
          this.screenshotsTotalPages.set(response.totalPages ?? 0);
          this.screenshotsTotalElements.set(response.totalElements ?? 0);
          this.screenshotsLoading.set(false);
          this.loadPageImages(content, routeSession, pageSession);
        },
        error: (error: unknown) => {
          if (
            routeSession !== this.routeSession ||
            pageSession !== this.screenshotSession
          ) {
            return;
          }
          this.screenshotsLoading.set(false);
          this.screenshotsError.set(automationErrorMessage(error, 'Could not load screenshots.'));
          if (isUnauthorized(error)) return;
          if (this.reportError() !== null) return;
          this.toast.error(
            automationErrorMessage(error, 'Could not load report screenshots. Please try again.'),
          );
        },
      });
  }

  private loadPageImages(
    items: AutomationScreenshot[],
    routeSession: number,
    pageSession: number,
  ): void {
    const id = this.reportId();
    if (id === null) return;
    const initialStates: Record<number, ImageState> = {};
    for (const item of items) {
      initialStates[item.index] = { status: 'loading' };
    }
    this.imageStates.set(initialStates);

    for (const item of items) {
      this.automationService
        .getScreenshotImage(id, item.index)
        .pipe(takeUntil(this.pageClose$), takeUntilDestroyed(this.destroyRef))
        .subscribe({
          next: (blob) => {
            if (
              routeSession !== this.routeSession ||
              pageSession !== this.screenshotSession
            ) {
              return;
            }
            if (!this.screenshots().some((shot) => shot.index === item.index)) return;
            if (typeof URL.createObjectURL !== 'function') {
              this.setImageState(item.index, { status: 'error' });
              return;
            }
            const url = URL.createObjectURL(blob);
            if (
              routeSession !== this.routeSession ||
              pageSession !== this.screenshotSession
            ) {
              this.revokeObjectUrl(url);
              return;
            }
            const previousUrl = this.activeObjectUrls.get(item.index);
            if (previousUrl) this.revokeObjectUrl(previousUrl);
            this.activeObjectUrls.set(item.index, url);
            this.setImageState(item.index, { status: 'ready', url });
          },
          error: () => {
            if (
              routeSession !== this.routeSession ||
              pageSession !== this.screenshotSession
            ) {
              return;
            }
            this.setImageState(item.index, { status: 'error' });
          },
        });
    }
  }

  private setImageState(index: number, state: ImageState): void {
    this.imageStates.update((states) => ({ ...states, [index]: state }));
  }

  private openImageDialog(): void {
    const dialog = this.imageModal()?.nativeElement;
    if (dialog && !dialog.open && typeof dialog.showModal === 'function') {
      dialog.showModal();
    }
  }

  private revokeObjectUrls(): void {
    for (const url of this.activeObjectUrls.values()) {
      this.revokeObjectUrl(url);
    }
    this.activeObjectUrls.clear();
  }

  private revokeObjectUrl(url: string): void {
    if (typeof URL.revokeObjectURL === 'function') {
      URL.revokeObjectURL(url);
    }
  }
}
