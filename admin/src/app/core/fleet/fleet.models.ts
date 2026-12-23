export interface VehicleResponse {
  id: number;
  regNo: string;
  color: string | null;
  isActive: boolean;
  verified: boolean;
  carModelId: number;
  carModelName: string;
  carMakeId: number;
  carMakeName: string;
  driverId: number;
  driverName: string | null;
  packageTypeId: number | null;
  packageTypeName: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  images: string[];
}

export interface CreateVehicleRequest {
  regNo: string;
  color: string | null;
  carModelId: number;
  driverId: number;
  packageTypeId: number | null;
  isActive: boolean;
  verified: boolean;
}

export type UpdateVehicleRequest = CreateVehicleRequest;

export interface CarModel {
  id: number;
  name: string;
}

export interface CarMake {
  id: number;
  name: string;
  models: CarModel[];
}

export interface PackageType {
  id: number;
  name: string;
}

export interface Driver {
  id: number;
  name: string;
}

export const FLEET_SEARCH_RADIUS_KM = 15;
export const FLEET_SEARCH_RADIUS_METERS = 15_000;
export const FLEET_STALE_AFTER_MS = 120_000;
export const FLEET_STALE_SWEEP_INTERVAL_MS = 15_000;
export const FLEET_ANIMATION_DURATION_MS = 1_000;
export const FLEET_HEARTBEAT_INTERVAL_MS = 30_000;
export const FLEET_MAX_RECONNECT_ATTEMPTS = 5;
export const FLEET_FORBIDDEN_MESSAGE = 'Live tracking is unavailable for this account.';
export const FLEET_STORAGE_UNAVAILABLE_MESSAGE =
  'Live fleet data is temporarily unavailable. It will refresh on the next update.';

export type FleetConnectionState =
  'connecting' | 'connected' | 'reconnecting' | 'offline' | 'error';

export interface FleetLocation {
  driverId: number;
  driverName: string;
  latitude: number;
  longitude: number;
  updatedAt: string;
}

export interface FleetTicketResponse {
  ticket: string;
  expiresInSeconds: number;
}

export interface FleetViewport {
  latitude: number;
  longitude: number;
  radiusKm: number;
}

export interface ClientViewportFrame extends FleetViewport {
  type: 'VIEWPORT';
}

export interface ClientPingFrame {
  type: 'PING';
}

export type FleetClientFrame = ClientViewportFrame | ClientPingFrame;

export interface SnapshotFrame {
  type: 'SNAPSHOT';
  locations: FleetLocation[];
}

export interface LocationFrame {
  type: 'LOCATION';
  location: FleetLocation;
}

export interface RemovedFrame {
  type: 'REMOVED';
  driverId: number;
}

export interface FleetErrorFrame {
  type: 'ERROR';
  code: string;
  message: string;
}

export type FleetServerFrame = SnapshotFrame | LocationFrame | RemovedFrame | FleetErrorFrame;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isFiniteNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

export function isFleetLocation(value: unknown): value is FleetLocation {
  if (!isRecord(value)) return false;
  const driverId = value['driverId'];
  const driverName = value['driverName'];
  const latitude = value['latitude'];
  const longitude = value['longitude'];
  const updatedAt = value['updatedAt'];
  if (!isFiniteNumber(driverId) || typeof driverName !== 'string') return false;
  if (!isFiniteNumber(latitude) || latitude < -90 || latitude > 90) return false;
  if (!isFiniteNumber(longitude) || longitude < -180 || longitude > 180) return false;
  return (
    typeof updatedAt === 'string' && updatedAt.length > 0 && Number.isFinite(Date.parse(updatedAt))
  );
}

export function isSnapshotFrame(value: unknown): value is SnapshotFrame {
  if (!isRecord(value) || value['type'] !== 'SNAPSHOT') return false;
  const locations = value['locations'];
  return Array.isArray(locations) && locations.every(isFleetLocation);
}

export function isLocationFrame(value: unknown): value is LocationFrame {
  if (!isRecord(value) || value['type'] !== 'LOCATION') return false;
  return isFleetLocation(value['location']);
}

export function isRemovedFrame(value: unknown): value is RemovedFrame {
  if (!isRecord(value) || value['type'] !== 'REMOVED') return false;
  return isFiniteNumber(value['driverId']);
}

export function isFleetErrorFrame(value: unknown): value is FleetErrorFrame {
  if (!isRecord(value) || value['type'] !== 'ERROR') return false;
  return typeof value['code'] === 'string' && typeof value['message'] === 'string';
}

export function parseFleetServerFrame(raw: string): FleetServerFrame | null {
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!isRecord(parsed)) return null;

  switch (parsed['type']) {
    case 'SNAPSHOT':
      return isSnapshotFrame(parsed) ? parsed : null;
    case 'LOCATION':
      return isLocationFrame(parsed) ? parsed : null;
    case 'REMOVED':
      return isRemovedFrame(parsed) ? parsed : null;
    case 'ERROR':
      return isFleetErrorFrame(parsed) ? parsed : null;
    default:
      return null;
  }
}

export function readFrameType(raw: string): string | null {
  try {
    const parsed: unknown = JSON.parse(raw);
    if (isRecord(parsed) && typeof parsed['type'] === 'string') {
      return parsed['type'];
    }
  } catch {
    // Malformed JSON has no readable frame type.
  }
  return null;
}
