import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnDestroy,
  OnInit,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';
import { PortalShell, PortalShellSection } from '../../../shared/portal-shell/portal-shell';
import { AuthService } from '../../../core/auth/auth.service';
import { DriverLocationRequest } from '../../../core/driver/driver.models';
import { DriverService } from '../../../core/driver/driver.service';
import { toDriverLocation } from '../../../core/driver/location.util';
import { PresenceSocketService } from '../../../core/presence/presence-socket.service';
import { PresenceStore } from '../../../core/presence/presence.store';
import { ToastService } from '../../../core/toast/toast.service';

export type DriverLocationState =
  'locating' | 'granted' | 'transient-error' | 'denied' | 'unsupported';

export const PERMISSION_DENIED = 1;
export const RETRY_DELAY_MS = 10_000;
export const BROADCAST_INTERVAL_MS = 30_000;
export const LOCATION_REQUIRED_TOAST = 'Location access is required. You have been logged out.';
export const LOCATION_TRANSIENT_TOAST = 'Unable to get your location. Retrying in 10 seconds.';
export const POSITION_OPTIONS: PositionOptions = {
  enableHighAccuracy: true,
  timeout: 10_000,
  maximumAge: 0,
};

@Component({
  selector: 'app-driver-area',
  imports: [PortalShell, RouterOutlet],
  templateUrl: './driver-area.html',
  styleUrl: './driver-area.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DriverArea implements OnInit, OnDestroy {
  private readonly auth = inject(AuthService);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);
  private readonly driverService = inject(DriverService);
  private readonly presenceSocket = inject(PresenceSocketService);
  private readonly presenceStore = inject(PresenceStore);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly state = signal<DriverLocationState>('locating');
  private readonly currentUrl = signal(this.router.url);
  protected readonly activeSection = computed<PortalShellSection>(() =>
    this.currentUrl().startsWith('/driver/chat') ? 'driver-chat' : 'driver-deliveries',
  );

  private locationStarted = false;
  private terminating = false;
  private latestPosition: DriverLocationRequest | null = null;
  private watchId: number | null = null;
  private retryTimer: ReturnType<typeof setTimeout> | null = null;
  private broadcastTimer: ReturnType<typeof setInterval> | null = null;

  constructor() {
    this.router.events
      .pipe(
        filter((event): event is NavigationEnd => event instanceof NavigationEnd),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => {
        this.currentUrl.set(this.router.url);
      });
    effect(() => {
      if (this.auth.token() === null) {
        this.stopPresence();
      }
    });
  }

  ngOnInit(): void {
    this.presenceSocket.start();
    this.presenceStore.refreshConversations();
    this.attemptLocation();
  }

  ngOnDestroy(): void {
    this.terminating = true;
    this.stopBroadcastTimer();
    this.clearRetryTimer();
    this.stopWatch();
    this.stopPresence();
  }

  protected retry(): void {
    this.attemptLocation();
  }

  private attemptLocation(): void {
    if (this.terminating) return;
    this.clearRetryTimer();
    this.state.set('locating');
    const geolocation = this.geolocation();
    if (!geolocation) {
      this.handleFatal('unsupported');
      return;
    }
    geolocation.getCurrentPosition(
      (position) => this.onInitialPosition(position),
      (error) => this.onInitialError(error),
      POSITION_OPTIONS,
    );
  }

  private onInitialPosition(position: GeolocationPosition): void {
    if (this.terminating) return;
    this.clearRetryTimer();
    this.state.set('granted');
    const geolocation = this.geolocation();
    if (geolocation) {
      this.watchId = geolocation.watchPosition(
        (next) => this.onWatchPosition(next),
        (error) => this.onWatchError(error),
        POSITION_OPTIONS,
      );
    }
    if (this.terminating) return;
    this.locationStarted = true;
    const initial = toDriverLocation(position.coords.latitude, position.coords.longitude);
    if (initial) this.latestPosition = initial;
    this.broadcastPosition();
    this.startBroadcastTimer();
  }

  private onInitialError(error: GeolocationPositionError): void {
    if (this.terminating) return;
    if (error?.code === PERMISSION_DENIED) {
      this.handleFatal('denied');
      return;
    }
    this.state.set('transient-error');
    this.toast.error(LOCATION_TRANSIENT_TOAST);
    this.scheduleRetry();
  }

  private onWatchPosition(position: GeolocationPosition): void {
    if (this.terminating) return;
    const next = toDriverLocation(position.coords.latitude, position.coords.longitude);
    if (next) this.latestPosition = next;
  }

  private onWatchError(error: GeolocationPositionError): void {
    if (this.terminating) return;
    if (error?.code === PERMISSION_DENIED) {
      this.handleFatal('denied');
    }
  }

  private handleFatal(reason: 'denied' | 'unsupported'): void {
    if (this.terminating) return;
    this.terminating = true;
    this.stopBroadcastTimer();
    this.clearRetryTimer();
    this.stopWatch();
    this.stopPresence();
    this.state.set(reason);
    if (this.locationStarted) {
      this.driverService.deleteLocation().subscribe({ error: () => undefined });
    }
    this.auth.logout();
    this.toast.error(LOCATION_REQUIRED_TOAST);
    void this.router.navigate(['/login']);
  }

  private stopPresence(): void {
    this.presenceSocket.stop();
    this.presenceStore.clear();
  }

  private scheduleRetry(): void {
    if (this.terminating) return;
    this.clearRetryTimer();
    this.retryTimer = setTimeout(() => {
      this.retryTimer = null;
      this.attemptLocation();
    }, RETRY_DELAY_MS);
  }

  private broadcastPosition(): void {
    if (this.terminating || !this.latestPosition) return;
    this.driverService.updateLocation(this.latestPosition).subscribe({ error: () => undefined });
  }

  private startBroadcastTimer(): void {
    this.stopBroadcastTimer();
    this.broadcastTimer = setInterval(() => this.broadcastPosition(), BROADCAST_INTERVAL_MS);
  }

  private stopBroadcastTimer(): void {
    if (this.broadcastTimer !== null) {
      clearInterval(this.broadcastTimer);
      this.broadcastTimer = null;
    }
  }

  private clearRetryTimer(): void {
    if (this.retryTimer !== null) {
      clearTimeout(this.retryTimer);
      this.retryTimer = null;
    }
  }

  private stopWatch(): void {
    if (this.watchId !== null) {
      this.geolocation()?.clearWatch(this.watchId);
      this.watchId = null;
    }
  }

  private geolocation(): Geolocation | null {
    if (typeof navigator === 'undefined' || !navigator.geolocation) return null;
    return navigator.geolocation;
  }
}
