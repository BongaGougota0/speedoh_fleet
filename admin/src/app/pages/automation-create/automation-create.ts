import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { Router } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';
import { AutomationService } from '../../core/automation/automation.service';
import {
  AUTOMATION_SCENARIO_OPTIONS,
  CreateAutomationJobRequest,
} from '../../core/automation/automation.models';
import { automationErrorMessage } from '../../core/automation/automation-error';
import { isUnauthorized } from '../../core/http/problem-detail';
import { ToastService } from '../../core/toast/toast.service';

function nonBlank(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  return typeof value === 'string' && value.trim().length > 0 ? null : { required: true };
}

@Component({
  selector: 'app-automation-create',
  imports: [DashboardShell, ReactiveFormsModule],
  templateUrl: './automation-create.html',
  styleUrl: './automation-create.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AutomationCreate implements OnInit {
  private readonly automationService = inject(AutomationService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly fb = inject(FormBuilder);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly scenarios = signal<string[]>([...AUTOMATION_SCENARIO_OPTIONS]);
  protected readonly scenariosLoading = signal(false);
  protected readonly scenariosError = signal<string | null>(null);
  protected readonly submitting = signal(false);

  protected readonly form = this.fb.nonNullable.group({
    name: ['', [nonBlank, Validators.maxLength(255)]],
    description: ['', [Validators.maxLength(2000)]],
    expression: ['', [nonBlank]],
    clazzJndi: ['', [Validators.required]],
  });

  protected readonly canSubmit = computed(() => !this.submitting() && this.scenarios().length > 0);

  ngOnInit(): void {
    this.loadScenarios();
  }

  protected loadScenarios(): void {
    this.scenariosLoading.set(true);
    this.scenariosError.set(null);
    this.automationService
      .getScenarios()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (scenarios) => {
          if (Array.isArray(scenarios) && scenarios.length > 0) {
            this.scenarios.set(scenarios);
          }
          this.scenariosLoading.set(false);
        },
        error: (error: unknown) => {
          this.scenariosLoading.set(false);
          if (isUnauthorized(error)) {
            this.scenariosError.set('Could not load scenarios.');
          } else {
            const message = automationErrorMessage(
              error,
              'Could not load scenarios. Using the bundled scenario classes.',
            );
            this.scenariosError.set(message);
            this.toast.error(message);
          }
        },
      });
  }

  protected onSubmit(event: Event): void {
    event.preventDefault();
    if (!this.canSubmit()) return;
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    const raw = this.form.getRawValue();
    const name = raw.name.trim();
    const expression = raw.expression.trim();
    const description = raw.description.trim();
    if (name.length === 0 || expression.length === 0 || raw.clazzJndi.trim().length === 0) {
      this.form.markAllAsTouched();
      return;
    }

    const payload: CreateAutomationJobRequest = {
      name,
      description: description.length > 0 ? description : null,
      expression,
      clazzJndi: raw.clazzJndi,
    };

    this.submitting.set(true);
    this.automationService
      .createJob(payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.submitting.set(false);
          this.toast.success('Automation test created.');
          void this.router.navigate(['/automation/jobs']);
        },
        error: (error: unknown) => {
          this.submitting.set(false);
          if (isUnauthorized(error)) return;
          this.toast.error(
            automationErrorMessage(error, 'Could not create automation test. Please try again.'),
          );
        },
      });
  }
}
