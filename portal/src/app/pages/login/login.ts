import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { Skeleton } from '../../shared/skeleton/skeleton';
import { AuthService } from '../../core/auth/auth.service';
import { PORTAL_ACCESS_DENIED_TOAST, portalHomeForRoles } from '../../core/auth/auth.models';
import { ToastService } from '../../core/toast/toast.service';
import { problemDetailMessage } from '../../core/http/problem-detail';

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, Skeleton],
  templateUrl: './login.html',
  styleUrl: './login.css',
  host: { class: 'auth-page' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Login {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);

  protected readonly submitting = signal(false);
  protected readonly form = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', Validators.required],
    remember: [false],
  });

  constructor() {
    if (this.auth.isAuthenticated()) {
      this.routeForRoles(this.auth.user()?.roles);
    }
  }

  protected onSubmit(event: Event): void {
    event.preventDefault();
    if (this.submitting()) return;
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const { email, password, remember } = this.form.getRawValue();
    this.submitting.set(true);
    this.auth.login(email, password, remember).subscribe({
      next: (response) => {
        this.submitting.set(false);
        const decodedRoles = this.auth.user()?.roles;
        const roles =
          decodedRoles && decodedRoles.length > 0 ? decodedRoles : (response.user?.roles ?? []);
        const home = portalHomeForRoles(roles);
        if (!home) {
          this.auth.logout();
          this.toast.error(PORTAL_ACCESS_DENIED_TOAST);
          return;
        }
        void this.router.navigate([home]);
      },
      error: (error: unknown) => {
        this.submitting.set(false);
        this.toast.error(problemDetailMessage(error, 'Unable to log in. Please try again.'));
      },
    });
  }

  private routeForRoles(roles: readonly string[] | null | undefined): void {
    const home = portalHomeForRoles(roles);
    if (home) {
      void this.router.navigate([home]);
      return;
    }
    this.auth.logout();
    this.toast.error(PORTAL_ACCESS_DENIED_TOAST);
  }
}
