import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { PresenceStore } from '../../core/presence/presence.store';
import { ToastService } from '../../core/toast/toast.service';

export type DashboardSection =
  | 'orders'
  | 'fleet'
  | 'live-tracking'
  | 'chat'
  | 'automation-create'
  | 'automation-jobs';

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
  private readonly presenceStore = inject(PresenceStore);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);

  protected readonly onlineCounterpartCount = this.presenceStore.onlineCounterpartCount;

  protected readonly displayName = computed(() => {
    const user = this.auth.user();
    return user?.name?.trim() || user?.email?.trim() || 'Admin Account';
  });

  protected chatBadgeLabel(count: number): string {
    return count === 1 ? '1 counterpart online' : `${count} counterparts online`;
  }

  protected logout(): void {
    this.presenceStore.stop();
    this.auth.logout();
    this.toast.info('You have been logged out.');
    void this.router.navigate(['/login']);
  }
}
