import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { PresenceStore } from '../../core/presence/presence.store';
import { ToastService } from '../../core/toast/toast.service';
import { DriverService } from '../../core/driver/driver.service';

export type PortalShellRole = 'client' | 'driver';
export type PortalShellSection =
  'client-orders' | 'client-new-order' | 'driver-deliveries' | 'driver-chat';

@Component({
  selector: 'app-portal-shell',
  imports: [RouterLink],
  templateUrl: './portal-shell.html',
  styleUrl: './portal-shell.css',
  host: { class: 'dashboard' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PortalShell {
  readonly role = input.required<PortalShellRole>();
  readonly active = input.required<PortalShellSection>();

  private readonly auth = inject(AuthService);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);
  private readonly driverService = inject(DriverService);
  private readonly presenceStore = inject(PresenceStore);

  protected readonly onlineCounterpartCount = this.presenceStore.onlineCounterpartCount;

  protected readonly brandName = computed(() =>
    this.role() === 'client' ? 'Speedoh Client' : 'Speedoh Driver',
  );

  protected readonly displayName = computed(() => {
    const user = this.auth.user();
    return (
      user?.name?.trim() ||
      user?.email?.trim() ||
      (this.role() === 'client' ? 'Client Account' : 'Driver Account')
    );
  });

  protected chatBadgeLabel(count: number): string {
    return count === 1 ? '1 counterpart online' : `${count} counterparts online`;
  }

  protected logout(): void {
    if (this.role() === 'driver') {
      this.driverService.deleteLocation().subscribe({ error: () => undefined });
    }
    this.auth.logout();
    this.toast.info('You have been logged out.');
    void this.router.navigate(['/login']);
  }
}
