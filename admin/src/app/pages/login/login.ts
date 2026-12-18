import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { SiteHeader } from '../../shared/site-header/site-header';
import { SiteFooter } from '../../shared/site-footer/site-footer';
import { Skeleton } from '../../shared/skeleton/skeleton';
import { AuthService } from '../../core/auth/auth.service';
import { hasAdminRole } from '../../core/auth/auth.models';
import { ToastService } from '../../core/toast/toast.service';
import { problemDetailMessage } from '../../core/http/problem-detail';

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, SiteHeader, SiteFooter, Skeleton],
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
      if (this.auth.isAdmin()) {
        void this.router.navigate(['/orders']);
      } else {
        this.auth.logout();
      }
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
        const roles = response.user?.roles ?? this.auth.user()?.roles;
        if (!hasAdminRole(roles)) {
          this.auth.logout();
          this.toast.error('Admin access required.');
          return;
        }
        const name = response.user?.name?.trim() || response.user?.email?.trim() || 'Admin';
        this.toast.success(`Welcome back, ${name}!`);
        void this.router.navigate(['/orders']);
      },
      error: (error: unknown) => {
        this.submitting.set(false);
        this.toast.error(problemDetailMessage(error, 'Unable to log in. Please try again.'));
      },
    });
  }
}
