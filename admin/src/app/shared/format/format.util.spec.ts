import {
  formatDateTime,
  formatDeliveryStatus,
  formatOrderStatus,
  formatSchedule,
  formatZar,
} from './format.util';

describe('format utilities', () => {
  describe('formatOrderStatus', () => {
    it('maps known payment statuses to display labels', () => {
      expect(formatOrderStatus('pending')).toBe('Pending');
      expect(formatOrderStatus('request')).toBe('Request');
      expect(formatOrderStatus('review')).toBe('Review');
      expect(formatOrderStatus('failed')).toBe('Failed');
      expect(formatOrderStatus('cancelled')).toBe('Cancelled');
      expect(formatOrderStatus('successful')).toBe('Successful');
    });

    it('falls back to the raw value for unknown statuses', () => {
      expect(formatOrderStatus('refunded')).toBe('refunded');
    });

    it('returns an em dash for missing statuses', () => {
      expect(formatOrderStatus(null)).toBe('—');
      expect(formatOrderStatus(undefined)).toBe('—');
      expect(formatOrderStatus('')).toBe('—');
    });
  });

  describe('formatDeliveryStatus', () => {
    it('maps pending and completed to display labels', () => {
      expect(formatDeliveryStatus('pending')).toBe('Pending');
      expect(formatDeliveryStatus('completed')).toBe('Completed');
    });

    it('falls back to the raw value for unknown statuses', () => {
      expect(formatDeliveryStatus('in_transit')).toBe('in_transit');
    });

    it('returns an em dash for missing statuses', () => {
      expect(formatDeliveryStatus(null)).toBe('—');
      expect(formatDeliveryStatus(undefined)).toBe('—');
      expect(formatDeliveryStatus('')).toBe('—');
    });
  });

  describe('formatZar', () => {
    it('formats ZAR with prefix, comma grouping and two decimals', () => {
      expect(formatZar(1350)).toBe('R 1,350.00');
      expect(formatZar(277)).toBe('R 277.00');
      expect(formatZar(1234567.5)).toBe('R 1,234,567.50');
    });

    it('formats zero and negative amounts', () => {
      expect(formatZar(0)).toBe('R 0.00');
      expect(formatZar(-985.5)).toBe('-R 985.50');
    });

    it('returns an em dash for missing or invalid amounts', () => {
      expect(formatZar(null)).toBe('—');
      expect(formatZar(undefined)).toBe('—');
      expect(formatZar(Number.NaN)).toBe('—');
    });
  });

  describe('formatDateTime', () => {
    it('formats date-times as dd MMM yyyy hh:mm a with lowercase period', () => {
      expect(formatDateTime('2026-02-01T08:00:00')).toBe('01 Feb 2026 08:00 am');
      expect(formatDateTime('2026-04-06T18:42:15')).toBe('06 Apr 2026 06:42 pm');
    });

    it('handles midnight and noon', () => {
      expect(formatDateTime('2026-02-01T00:05:00')).toBe('01 Feb 2026 12:05 am');
      expect(formatDateTime('2026-02-01T12:05:00')).toBe('01 Feb 2026 12:05 pm');
    });

    it('returns an em dash for missing or malformed dates', () => {
      expect(formatDateTime(null)).toBe('—');
      expect(formatDateTime(undefined)).toBe('—');
      expect(formatDateTime('')).toBe('—');
      expect(formatDateTime('not-a-date')).toBe('—');
      expect(formatDateTime('2026-13-01T08:00:00')).toBe('—');
    });
  });

  describe('formatSchedule', () => {
    it('combines a date and time into the shared date-time format', () => {
      expect(formatSchedule('2026-02-01', '08:00:00')).toBe('01 Feb 2026 08:00 am');
      expect(formatSchedule('2026-04-06', '18:42')).toBe('06 Apr 2026 06:42 pm');
    });

    it('returns an em dash when either part is missing or invalid', () => {
      expect(formatSchedule(null, '08:00')).toBe('—');
      expect(formatSchedule('2026-02-01', null)).toBe('—');
      expect(formatSchedule(undefined, undefined)).toBe('—');
      expect(formatSchedule('2026-02-01', '08:00:00')).toBe('01 Feb 2026 08:00 am');
      expect(formatSchedule('not-a-date', '08:00')).toBe('—');
      expect(formatSchedule('2026-02-01', 'not-a-time')).toBe('—');
    });
  });
});
