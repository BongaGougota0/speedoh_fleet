import { isPlatformBrowser } from '@angular/common';
import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  OnDestroy,
  PLATFORM_ID,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import * as L from 'leaflet';
import {
  FLEET_SEARCH_RADIUS_KM,
  FLEET_SEARCH_RADIUS_METERS,
  FLEET_STALE_SWEEP_INTERVAL_MS,
  FLEET_STORAGE_UNAVAILABLE_MESSAGE,
  FleetErrorFrame,
  FleetLocation,
  SnapshotFrame,
} from '../../core/fleet/fleet.models';
import { FleetSocketService } from '../../core/fleet/fleet-socket.service';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';
import { FleetMarkerLayer } from './fleet-marker-layer';

const JOHANNESBURG_CENTER: L.LatLngTuple = [-26.2041, 28.0473];
const INITIAL_ZOOM = 12;
const OSM_TILE_URL = 'https://tile.openstreetmap.org/{z}/{x}/{y}.png';
const OSM_ATTRIBUTION =
  '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors';

@Component({
  selector: 'app-live-tracking',
  imports: [DashboardShell],
  templateUrl: './live-tracking.html',
  styleUrl: './live-tracking.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LiveTracking implements AfterViewInit, OnDestroy {
  private readonly socket = inject(FleetSocketService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly platformId = inject(PLATFORM_ID);
  private readonly mapContainer = viewChild<ElementRef<HTMLDivElement>>('mapContainer');

  private map: L.Map | null = null;
  private circle: L.Circle | null = null;
  private markers: FleetMarkerLayer | null = null;
  private sweepTimer: ReturnType<typeof setInterval> | null = null;

  protected readonly connectionState = this.socket.connectionState;
  protected readonly serviceError = this.socket.errorMessage;
  protected readonly serverError = signal<string | null>(null);
  protected readonly hasSnapshot = signal(false);
  protected readonly visibleDriverCount = signal(0);

  protected readonly loading = computed(() => {
    if (this.hasSnapshot()) return false;
    const state = this.connectionState();
    return state === 'connecting' || state === 'reconnecting';
  });

  protected readonly unavailable = computed(() => {
    if (this.hasSnapshot()) return false;
    const state = this.connectionState();
    return state === 'offline' || state === 'error';
  });

  protected readonly empty = computed(() => this.hasSnapshot() && this.visibleDriverCount() === 0);

  protected readonly errorMessage = computed(() => this.serverError() ?? this.serviceError());

  protected readonly statusState = computed(() => {
    if (this.connectionState() === 'connected' && this.serverError() !== null) return 'error';
    return this.connectionState();
  });

  protected readonly statusLabel = computed(() => {
    if (this.connectionState() === 'connected') {
      return this.serverError() === null ? 'Live' : 'Service issue';
    }
    switch (this.connectionState()) {
      case 'connecting':
        return 'Connecting…';
      case 'reconnecting':
        return 'Reconnecting…';
      case 'error':
        return 'Connection error';
      case 'offline':
        return 'Offline';
      default:
        return '';
    }
  });

  private readonly onMoveEnd = (): void => this.handleMoveEnd();

  constructor() {
    this.socket.snapshots$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.applySnapshot(frame));
    this.socket.locations$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.applyLocation(frame.location));
    this.socket.removals$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.removeDriver(frame.driverId));
    this.socket.errors$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.showServerError(frame));
  }

  ngAfterViewInit(): void {
    if (!isPlatformBrowser(this.platformId)) return;
    const container = this.mapContainer()?.nativeElement;
    if (!container) return;

    const map = L.map(container, { center: JOHANNESBURG_CENTER, zoom: INITIAL_ZOOM });
    this.map = map;
    L.tileLayer(OSM_TILE_URL, { attribution: OSM_ATTRIBUTION }).addTo(map);
    this.circle = L.circle(JOHANNESBURG_CENTER, {
      radius: FLEET_SEARCH_RADIUS_METERS,
      interactive: false,
      className: 'fleet-radius',
    }).addTo(map);
    this.markers = new FleetMarkerLayer(map);
    map.on('moveend', this.onMoveEnd);
    this.sweepTimer = setInterval(() => this.sweepStale(), FLEET_STALE_SWEEP_INTERVAL_MS);
    this.socket.connect({
      latitude: JOHANNESBURG_CENTER[0],
      longitude: JOHANNESBURG_CENTER[1],
      radiusKm: FLEET_SEARCH_RADIUS_KM,
    });
  }

  ngOnDestroy(): void {
    this.socket.disconnect();
    if (this.sweepTimer !== null) {
      clearInterval(this.sweepTimer);
      this.sweepTimer = null;
    }
    this.map?.off('moveend', this.onMoveEnd);
    this.markers?.destroy();
    this.markers = null;
    this.circle?.remove();
    this.circle = null;
    this.map?.remove();
    this.map = null;
  }

  private handleMoveEnd(): void {
    const map = this.map;
    if (!map) return;
    const center = map.getCenter();
    this.circle?.setLatLng([center.lat, center.lng]);
    this.socket.setViewport({
      latitude: center.lat,
      longitude: center.lng,
      radiusKm: FLEET_SEARCH_RADIUS_KM,
    });
  }

  private applySnapshot(frame: SnapshotFrame): void {
    const markers = this.markers;
    if (!markers) return;
    this.serverError.set(null);
    const now = Date.now();
    markers.replaceSnapshot(frame.locations, now);
    markers.sweepStale(now);
    this.hasSnapshot.set(true);
    this.syncVisibleCount();
  }

  private applyLocation(location: FleetLocation): void {
    const markers = this.markers;
    if (!markers) return;
    this.serverError.set(null);
    const now = Date.now();
    markers.upsert(location, now);
    markers.sweepStale(now);
    this.syncVisibleCount();
  }

  private removeDriver(driverId: number): void {
    this.markers?.remove(driverId);
    this.syncVisibleCount();
  }

  private sweepStale(): void {
    this.markers?.sweepStale(Date.now());
    this.syncVisibleCount();
  }

  private syncVisibleCount(): void {
    this.visibleDriverCount.set(this.markers?.size ?? 0);
  }

  private showServerError(frame: FleetErrorFrame): void {
    if (frame.code === 'STORAGE_UNAVAILABLE') {
      this.serverError.set(FLEET_STORAGE_UNAVAILABLE_MESSAGE);
      return;
    }
    this.serverError.set(frame.message || 'Live fleet data could not be updated.');
  }
}
