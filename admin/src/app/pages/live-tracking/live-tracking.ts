import { isPlatformBrowser } from '@angular/common';
import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnDestroy,
  PLATFORM_ID,
  inject,
  viewChild,
} from '@angular/core';
import * as L from 'leaflet';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';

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
  private readonly platformId = inject(PLATFORM_ID);
  private readonly mapContainer = viewChild<ElementRef<HTMLDivElement>>('mapContainer');
  private map: L.Map | null = null;

  ngAfterViewInit(): void {
    if (!isPlatformBrowser(this.platformId)) return;
    const container = this.mapContainer()?.nativeElement;
    if (!container) return;
    this.map = L.map(container, { center: JOHANNESBURG_CENTER, zoom: INITIAL_ZOOM });
    L.tileLayer(OSM_TILE_URL, { attribution: OSM_ATTRIBUTION }).addTo(this.map);
  }

  ngOnDestroy(): void {
    this.map?.remove();
    this.map = null;
  }
}
