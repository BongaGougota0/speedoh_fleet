import * as L from 'leaflet';
import {
  FLEET_ANIMATION_DURATION_MS,
  FLEET_STALE_AFTER_MS,
  FleetLocation,
} from '../../core/fleet/fleet.models';

interface Position {
  latitude: number;
  longitude: number;
}

interface DriverAnimation {
  frameId: number;
  startTime: number | null;
  from: Position;
  to: Position;
}

interface DriverEntry {
  marker: L.Marker;
  location: FleetLocation;
  updatedAtMs: number;
  position: Position;
  animation: DriverAnimation | null;
}

export function prefersReducedMotion(): boolean {
  return (
    typeof window !== 'undefined' &&
    typeof window.matchMedia === 'function' &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

export function formatUpdatedTime(updatedAt: string): string {
  const date = new Date(updatedAt);
  if (Number.isNaN(date.getTime())) return '—';
  const hours = String(date.getHours()).padStart(2, '0');
  const minutes = String(date.getMinutes()).padStart(2, '0');
  return `${hours}:${minutes}`;
}

function createPopupContent(location: FleetLocation): HTMLElement {
  const container = document.createElement('div');
  container.className = 'fleet-popup';
  const name = document.createElement('strong');
  name.textContent = location.driverName;
  const updated = document.createElement('small');
  updated.textContent = `Updated ${formatUpdatedTime(location.updatedAt)}`;
  container.append(name, updated);
  return container;
}

function createDriverIcon(): L.DivIcon {
  return L.divIcon({
    className: 'fleet-marker',
    html: '<i class="fa-solid fa-truck-fast" aria-hidden="true"></i>',
    iconSize: [28, 28],
    iconAnchor: [14, 14],
    popupAnchor: [0, -14],
  });
}

function parseUpdatedAt(updatedAt: string, now: number): number {
  const parsed = Date.parse(updatedAt);
  return Number.isFinite(parsed) ? parsed : now;
}

export class FleetMarkerLayer {
  private readonly entries = new Map<number, DriverEntry>();

  constructor(private readonly map: L.Map) {}

  get size(): number {
    return this.entries.size;
  }

  replaceSnapshot(locations: readonly FleetLocation[], now: number): void {
    for (const entry of this.entries.values()) {
      this.cancelAnimation(entry);
      entry.marker.remove();
    }
    this.entries.clear();

    for (const location of locations) {
      this.entries.set(location.driverId, this.createEntry(location, now));
    }
  }

  upsert(location: FleetLocation, now: number): void {
    const existing = this.entries.get(location.driverId);
    if (!existing) {
      this.entries.set(location.driverId, this.createEntry(location, now));
      return;
    }

    existing.location = location;
    existing.updatedAtMs = parseUpdatedAt(location.updatedAt, now);
    existing.marker.setPopupContent(createPopupContent(location));
    this.updateMarkerAccessibility(existing.marker, location);
    this.animate(existing, { latitude: location.latitude, longitude: location.longitude });
  }

  remove(driverId: number): void {
    const entry = this.entries.get(driverId);
    if (!entry) return;
    this.cancelAnimation(entry);
    entry.marker.remove();
    this.entries.delete(driverId);
  }

  sweepStale(now: number): void {
    const staleDriverIds: number[] = [];
    for (const [driverId, entry] of this.entries) {
      if (now - entry.updatedAtMs > FLEET_STALE_AFTER_MS) {
        staleDriverIds.push(driverId);
      }
    }
    for (const driverId of staleDriverIds) {
      this.remove(driverId);
    }
  }

  destroy(): void {
    for (const entry of this.entries.values()) {
      this.cancelAnimation(entry);
      entry.marker.remove();
    }
    this.entries.clear();
  }

  private createEntry(location: FleetLocation, now: number): DriverEntry {
    const position: Position = { latitude: location.latitude, longitude: location.longitude };
    const marker = L.marker([position.latitude, position.longitude], {
      icon: createDriverIcon(),
      keyboard: true,
      title: location.driverName,
      alt: location.driverName,
      riseOnHover: true,
    });
    marker.bindPopup(createPopupContent(location));
    marker.addTo(this.map);
    this.updateMarkerAccessibility(marker, location);
    return {
      marker,
      location,
      updatedAtMs: parseUpdatedAt(location.updatedAt, now),
      position,
      animation: null,
    };
  }

  private updateMarkerAccessibility(marker: L.Marker, location: FleetLocation): void {
    const element = marker.getElement();
    if (!element) return;
    element.setAttribute('title', location.driverName);
    element.setAttribute(
      'aria-label',
      `${location.driverName}, updated ${formatUpdatedTime(location.updatedAt)}`,
    );
  }

  private animate(entry: DriverEntry, target: Position): void {
    this.cancelAnimation(entry);
    if (prefersReducedMotion()) {
      entry.position = { ...target };
      entry.marker.setLatLng([target.latitude, target.longitude]);
      return;
    }

    const animation: DriverAnimation = {
      frameId: 0,
      startTime: null,
      from: { ...entry.position },
      to: { ...target },
    };
    entry.animation = animation;

    const step = (timestamp: number): void => {
      if (entry.animation !== animation) return;
      if (animation.startTime === null) {
        animation.startTime = timestamp;
      }
      const elapsed = timestamp - animation.startTime;
      const progress = Math.min(Math.max(elapsed / FLEET_ANIMATION_DURATION_MS, 0), 1);
      const latitude =
        animation.from.latitude + (animation.to.latitude - animation.from.latitude) * progress;
      const longitude =
        animation.from.longitude + (animation.to.longitude - animation.from.longitude) * progress;
      entry.position = { latitude, longitude };
      entry.marker.setLatLng([latitude, longitude]);
      if (progress >= 1) {
        entry.animation = null;
        return;
      }
      animation.frameId = requestAnimationFrame(step);
    };

    animation.frameId = requestAnimationFrame(step);
  }

  private cancelAnimation(entry: DriverEntry): void {
    const animation = entry.animation;
    if (!animation) return;
    cancelAnimationFrame(animation.frameId);
    entry.animation = null;
  }
}
