import { HttpErrorResponse } from '@angular/common/http';
import { isUnauthorized, problemDetailMessage } from './problem-detail';

function httpError(status: number, error: unknown): HttpErrorResponse {
  return new HttpErrorResponse({ status, statusText: 'Error', error });
}

describe('problem detail utilities', () => {
  describe('isUnauthorized', () => {
    it('is true only for HTTP 401 responses', () => {
      expect(isUnauthorized(httpError(401, {}))).toBe(true);
      expect(isUnauthorized(httpError(403, {}))).toBe(false);
      expect(isUnauthorized(httpError(500, {}))).toBe(false);
      expect(isUnauthorized(new Error('boom'))).toBe(false);
      expect(isUnauthorized(null)).toBe(false);
    });
  });

  describe('problemDetailMessage', () => {
    it('returns the ProblemDetail detail when present', () => {
      expect(
        problemDetailMessage(
          httpError(400, { title: 'Bad Request', status: 400, detail: 'Weight is required' }),
          'Fallback',
        ),
      ).toBe('Weight is required');
    });

    it('returns the fallback when detail is missing, blank or not a string', () => {
      expect(problemDetailMessage(httpError(500, { title: 'Error' }), 'Fallback')).toBe(
        'Fallback',
      );
      expect(problemDetailMessage(httpError(500, { detail: '   ' }), 'Fallback')).toBe('Fallback');
      expect(problemDetailMessage(httpError(500, { detail: 42 }), 'Fallback')).toBe('Fallback');
      expect(problemDetailMessage(httpError(500, 'plain text'), 'Fallback')).toBe('Fallback');
      expect(problemDetailMessage(httpError(500, ['detail']), 'Fallback')).toBe('Fallback');
      expect(problemDetailMessage(httpError(500, null), 'Fallback')).toBe('Fallback');
    });

    it('returns the fallback for non-HTTP errors', () => {
      expect(problemDetailMessage(new Error('network'), 'Fallback')).toBe('Fallback');
      expect(problemDetailMessage(undefined, 'Fallback')).toBe('Fallback');
    });
  });
});
