import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';
import { Skeleton } from '../../shared/skeleton/skeleton';
import { AutomationService } from '../../core/automation/automation.service';
import { AutomationJobResponse } from '../../core/automation/automation.models';
import { automationErrorMessage } from '../../core/automation/automation-error';
import {
  AutomationStatusTone,
  orDash,
  statusLabel,
  statusTone,
} from '../../core/automation/automation-format';
import { isUnauthorized } from '../../core/http/problem-detail';
import { ToastService } from '../../core/toast/toast.service';

const PAGE_SIZES = [10, 20, 50];
const DEFAULT_PAGE_SIZE = 10;

interface JobRow {
  id: number;
  name: string;
  description: string;
  statusLabel: string;
  statusTone: AutomationStatusTone;
}

@Component({
  selector: 'app-automation-jobs',
  imports: [DashboardShell, RouterLink, Skeleton],
  templateUrl: './automation-jobs.html',
  styleUrl: './automation-jobs.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AutomationJobs implements OnInit {
  private readonly automationService = inject(AutomationService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private listSession = 0;

  protected readonly pageSizes = PAGE_SIZES;
  protected readonly jobs = signal<AutomationJobResponse[]>([]);
  protected readonly page = signal(0);
  protected readonly size = signal(DEFAULT_PAGE_SIZE);
  protected readonly totalElements = signal(0);
  protected readonly totalPages = signal(0);
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly rows = computed<JobRow[]>(() =>
    this.jobs().map((job) => ({
      id: job.id,
      name: orDash(job.name),
      description: orDash(job.description),
      statusLabel: statusLabel(job.status),
      statusTone: statusTone(job.status),
    })),
  );

  protected readonly skeletonRows = computed(() =>
    Array.from({ length: this.size() }, (_, index) => index),
  );

  ngOnInit(): void {
    this.loadJobs();
  }

  protected loadJobs(): void {
    const session = ++this.listSession;
    this.loading.set(true);
    this.error.set(null);
    this.automationService
      .getJobs(this.page(), this.size())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (response) => {
          if (session !== this.listSession) return;
          this.jobs.set(response.content ?? []);
          this.totalElements.set(response.totalElements ?? 0);
          this.totalPages.set(response.totalPages ?? 0);
          this.loading.set(false);
        },
        error: (error: unknown) => {
          if (session !== this.listSession) return;
          this.loading.set(false);
          this.jobs.set([]);
          this.totalElements.set(0);
          this.totalPages.set(0);
          this.error.set(automationErrorMessage(error, 'Could not load automation tests.'));
          if (isUnauthorized(error)) return;
          this.toast.error(
            automationErrorMessage(error, 'Could not load automation tests. Please try again.'),
          );
        },
      });
  }

  protected onSizeChange(event: Event): void {
    const value = Number((event.target as HTMLSelectElement).value);
    if (!this.pageSizes.includes(value)) return;
    this.size.set(value);
    this.page.set(0);
    this.loadJobs();
  }

  protected prevPage(): void {
    if (this.page() <= 0) return;
    this.page.update((page) => page - 1);
    this.loadJobs();
  }

  protected nextPage(): void {
    if (this.page() >= this.totalPages() - 1) return;
    this.page.update((page) => page + 1);
    this.loadJobs();
  }

  protected onRowKeydown(event: KeyboardEvent, id: number): void {
    if (event.target !== event.currentTarget) return;
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      this.openTest(id);
    }
  }

  protected openTest(id: number): void {
    void this.router.navigate(['/automation/tests', id]);
  }
}
