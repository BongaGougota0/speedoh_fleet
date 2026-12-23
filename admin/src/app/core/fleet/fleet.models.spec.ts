import {
  FLEET_ANIMATION_DURATION_MS,
  FLEET_FORBIDDEN_MESSAGE,
  FLEET_HEARTBEAT_INTERVAL_MS,
  FLEET_MAX_RECONNECT_ATTEMPTS,
  FLEET_SEARCH_RADIUS_KM,
  FLEET_SEARCH_RADIUS_METERS,
  FLEET_STALE_AFTER_MS,
  FLEET_STALE_SWEEP_INTERVAL_MS,
  FLEET_STORAGE_UNAVAILABLE_MESSAGE,
  FleetErrorFrame,
  FleetLocation,
  LocationFrame,
  RemovedFrame,
  SnapshotFrame,
  isFleetErrorFrame,
  isFleetLocation,
  isLocationFrame,
  isRemovedFrame,
  isSnapshotFrame,
  parseFleetServerFrame,
  readFrameType,
} from './fleet.models';

const location: FleetLocation = {
  driverId: 2,
  driverName: 'Sipho Driver',
  latitude: -26.2,
  longitude: 28.04,
  updatedAt: '2026-12-19T12:00:00.000Z',
};

describe('fleet models', () => {
  it('exposes the fleet contract constants', () => {
    expect(FLEET_SEARCH_RADIUS_KM).toBe(15);
    expect(FLEET_SEARCH_RADIUS_METERS).toBe(15_000);
    expect(FLEET_STALE_AFTER_MS).toBe(120_000);
    expect(FLEET_STALE_SWEEP_INTERVAL_MS).toBe(15_000);
    expect(FLEET_ANIMATION_DURATION_MS).toBe(1_000);
    expect(FLEET_HEARTBEAT_INTERVAL_MS).toBe(30_000);
    expect(FLEET_MAX_RECONNECT_ATTEMPTS).toBe(5);
    expect(FLEET_FORBIDDEN_MESSAGE).toBe('Live tracking is unavailable for this account.');
    expect(FLEET_STORAGE_UNAVAILABLE_MESSAGE).toBe(
      'Live fleet data is temporarily unavailable. It will refresh on the next update.',
    );
  });

  describe('isFleetLocation', () => {
    it('accepts a valid location including boundary coordinates', () => {
      expect(isFleetLocation(location)).toBe(true);
      expect(isFleetLocation({ ...location, latitude: -90, longitude: -180 })).toBe(true);
      expect(isFleetLocation({ ...location, latitude: 90, longitude: 180 })).toBe(true);
      expect(isFleetLocation({ ...location, driverId: 0 })).toBe(true);
      expect(isFleetLocation({ ...location, driverName: '' })).toBe(true);
    });

    it('rejects non-objects and arrays', () => {
      expect(isFleetLocation(null)).toBe(false);
      expect(isFleetLocation(undefined)).toBe(false);
      expect(isFleetLocation('location')).toBe(false);
      expect(isFleetLocation(42)).toBe(false);
      expect(isFleetLocation([])).toBe(false);
      expect(isFleetLocation([location])).toBe(false);
    });

    it('rejects missing or invalid driverId and driverName', () => {
      expect(isFleetLocation({ ...location, driverId: undefined })).toBe(false);
      expect(isFleetLocation({ ...location, driverId: '2' })).toBe(false);
      expect(isFleetLocation({ ...location, driverId: Number.NaN })).toBe(false);
      expect(isFleetLocation({ ...location, driverId: Number.POSITIVE_INFINITY })).toBe(false);
      expect(isFleetLocation({ ...location, driverName: undefined })).toBe(false);
      expect(isFleetLocation({ ...location, driverName: 2 })).toBe(false);
    });

    it('rejects non-finite or out-of-range coordinates', () => {
      expect(isFleetLocation({ ...location, latitude: -90.1 })).toBe(false);
      expect(isFleetLocation({ ...location, latitude: 90.1 })).toBe(false);
      expect(isFleetLocation({ ...location, latitude: Number.NaN })).toBe(false);
      expect(isFleetLocation({ ...location, latitude: Number.POSITIVE_INFINITY })).toBe(false);
      expect(isFleetLocation({ ...location, latitude: '26' })).toBe(false);
      expect(isFleetLocation({ ...location, longitude: -180.1 })).toBe(false);
      expect(isFleetLocation({ ...location, longitude: 180.1 })).toBe(false);
      expect(isFleetLocation({ ...location, longitude: Number.NaN })).toBe(false);
      expect(isFleetLocation({ ...location, longitude: Number.NEGATIVE_INFINITY })).toBe(false);
      expect(isFleetLocation({ ...location, longitude: '28' })).toBe(false);
    });

    it('rejects missing, empty or invalid updatedAt', () => {
      expect(isFleetLocation({ ...location, updatedAt: undefined })).toBe(false);
      expect(isFleetLocation({ ...location, updatedAt: '' })).toBe(false);
      expect(isFleetLocation({ ...location, updatedAt: 'not-a-date' })).toBe(false);
      expect(isFleetLocation({ ...location, updatedAt: 123 })).toBe(false);
    });
  });

  describe('frame type guards', () => {
    it('validates each server frame shape', () => {
      const snapshot: SnapshotFrame = { type: 'SNAPSHOT', locations: [location] };
      const emptySnapshot: SnapshotFrame = { type: 'SNAPSHOT', locations: [] };
      const locationFrame: LocationFrame = { type: 'LOCATION', location };
      const removed: RemovedFrame = { type: 'REMOVED', driverId: 2 };
      const error: FleetErrorFrame = { type: 'ERROR', code: 'INVALID_FRAME', message: 'Bad frame' };

      expect(isSnapshotFrame(snapshot)).toBe(true);
      expect(isSnapshotFrame(emptySnapshot)).toBe(true);
      expect(isLocationFrame(locationFrame)).toBe(true);
      expect(isRemovedFrame(removed)).toBe(true);
      expect(isFleetErrorFrame(error)).toBe(true);

      expect(isSnapshotFrame({ type: 'SNAPSHOT', locations: 'nope' })).toBe(false);
      expect(
        isSnapshotFrame({ type: 'SNAPSHOT', locations: [{ ...location, latitude: 99 }] }),
      ).toBe(false);
      expect(isSnapshotFrame({ type: 'LOCATION', location })).toBe(false);
      expect(isSnapshotFrame(null)).toBe(false);
      expect(isSnapshotFrame([])).toBe(false);

      expect(isLocationFrame({ type: 'LOCATION', location: { ...location, driverId: '2' } })).toBe(
        false,
      );
      expect(isLocationFrame({ type: 'LOCATION' })).toBe(false);
      expect(isLocationFrame({ type: 'SNAPSHOT', locations: [] })).toBe(false);

      expect(isRemovedFrame({ type: 'REMOVED', driverId: '2' })).toBe(false);
      expect(isRemovedFrame({ type: 'REMOVED', driverId: Number.NaN })).toBe(false);
      expect(isRemovedFrame({ type: 'REMOVED' })).toBe(false);
      expect(isRemovedFrame({ type: 'LOCATION', location })).toBe(false);

      expect(isFleetErrorFrame({ type: 'ERROR', code: 500, message: 'Bad' })).toBe(false);
      expect(isFleetErrorFrame({ type: 'ERROR', code: 'INVALID_FRAME', message: 500 })).toBe(false);
      expect(isFleetErrorFrame({ type: 'ERROR', code: 'INVALID_FRAME' })).toBe(false);
      expect(isFleetErrorFrame({ type: 'REMOVED', driverId: 2 })).toBe(false);
    });
  });

  describe('parseFleetServerFrame', () => {
    it('parses every valid server frame type', () => {
      const frames = [
        { type: 'SNAPSHOT', locations: [location] },
        { type: 'LOCATION', location },
        { type: 'REMOVED', driverId: 2 },
        { type: 'ERROR', code: 'INVALID_VIEWPORT', message: 'Invalid viewport' },
      ];
      expect(frames.map((frame) => parseFleetServerFrame(JSON.stringify(frame)))).toEqual(frames);
    });

    it('returns null for malformed JSON, non-objects and unknown types', () => {
      expect(parseFleetServerFrame('{not json')).toBeNull();
      expect(parseFleetServerFrame('null')).toBeNull();
      expect(parseFleetServerFrame('[]')).toBeNull();
      expect(parseFleetServerFrame('"text"')).toBeNull();
      expect(parseFleetServerFrame(JSON.stringify({ type: 7 }))).toBeNull();
      expect(parseFleetServerFrame(JSON.stringify({ type: 'PONG' }))).toBeNull();
      expect(parseFleetServerFrame(JSON.stringify({ noType: true }))).toBeNull();
      expect(
        parseFleetServerFrame(JSON.stringify({ type: 'PING', locations: [location] })),
      ).toBeNull();
    });

    it('returns null for malformed payloads of known frame types', () => {
      expect(parseFleetServerFrame(JSON.stringify({ type: 'SNAPSHOT' }))).toBeNull();
      expect(
        parseFleetServerFrame(JSON.stringify({ type: 'SNAPSHOT', locations: [{ driverId: 1 }] })),
      ).toBeNull();
      expect(
        parseFleetServerFrame(JSON.stringify({ type: 'LOCATION', location: null })),
      ).toBeNull();
      expect(parseFleetServerFrame(JSON.stringify({ type: 'REMOVED' }))).toBeNull();
      expect(
        parseFleetServerFrame(JSON.stringify({ type: 'ERROR', code: 'X', message: null })),
      ).toBeNull();
    });
  });

  describe('readFrameType', () => {
    it('returns only the frame type without exposing the payload', () => {
      const raw = JSON.stringify({
        type: 'TYPING',
        driverName: 'Secret Driver',
        content: 'secret payload',
      });
      const type = readFrameType(raw);
      expect(type).toBe('TYPING');
      expect(JSON.stringify(type)).not.toContain('Secret Driver');
      expect(JSON.stringify(type)).not.toContain('secret payload');
      expect(readFrameType(JSON.stringify({ type: 'ERROR' }))).toBe('ERROR');
      expect(readFrameType(JSON.stringify({ type: 7 }))).toBeNull();
      expect(readFrameType('{not json')).toBeNull();
      expect(readFrameType('[]')).toBeNull();
    });
  });
});
