import { DriverLocationRequest } from './driver.models';

const COORDINATE_SCALE = 10_000_000;

export function roundCoordinate(value: number): number | null {
  if (!Number.isFinite(value)) return null;
  const rounded = Math.round(value * COORDINATE_SCALE) / COORDINATE_SCALE;
  return Object.is(rounded, -0) ? 0 : rounded;
}

export function toDriverLocation(
  latitude: number,
  longitude: number,
): DriverLocationRequest | null {
  const lat = roundCoordinate(latitude);
  const lon = roundCoordinate(longitude);
  if (lat === null || lon === null) return null;
  return { latitude: lat, longitude: lon };
}
