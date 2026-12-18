import { roundCoordinate, toDriverLocation } from './location.util';

describe('location utilities', () => {
  describe('roundCoordinate', () => {
    it('rounds coordinates to seven decimal places', () => {
      expect(roundCoordinate(12.345678912)).toBe(12.3456789);
      expect(roundCoordinate(-33.12345678)).toBe(-33.1234568);
      expect(roundCoordinate(151.2093)).toBe(151.2093);
      expect(roundCoordinate(0)).toBe(0);
    });

    it('normalises negative zero to positive zero', () => {
      expect(Object.is(roundCoordinate(-0.00000001), 0)).toBe(true);
    });

    it('returns null for non-finite values', () => {
      expect(roundCoordinate(Number.NaN)).toBeNull();
      expect(roundCoordinate(Number.POSITIVE_INFINITY)).toBeNull();
      expect(roundCoordinate(Number.NEGATIVE_INFINITY)).toBeNull();
    });
  });

  describe('toDriverLocation', () => {
    it('returns a rounded location request', () => {
      expect(toDriverLocation(-33.123456789, 151.987654321)).toEqual({
        latitude: -33.1234568,
        longitude: 151.9876543,
      });
    });

    it('returns null when either coordinate is not finite', () => {
      expect(toDriverLocation(Number.NaN, 10)).toBeNull();
      expect(toDriverLocation(10, Number.POSITIVE_INFINITY)).toBeNull();
    });
  });
});
