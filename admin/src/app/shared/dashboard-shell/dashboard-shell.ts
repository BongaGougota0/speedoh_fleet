import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { ToastService } from '../../core/toast/toast.service';

export type DashboardSection = 'orders' | 'fleet' | 'live-tracking';

@Component({
  selector: 'app-dashboard-shell',
  imports: [RouterLink],
  templateUrl: './dashboard-shell.html',
  styleUrl: './dashboard-shell.css',
  host: { class: 'dashboard' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardShell {
  readonly active = input.required<DashboardSection>();

  private readonly auth = inject(AuthService);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);

  protected readonly displayName = computed(() => {
    const user = this.auth.user();
    return user?.name?.trim() || user?.email?.trim() || 'Admin Account';
  });

  protected logout(): void {
    this.auth.logout();
    this.toast.info('You have been logged out.');
    void this.router.navigate(['/login']);
  }
}
