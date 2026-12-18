import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY, LoginResponse, hasAdminRole } from './auth.models';
import { AuthService } from './auth.service';
import { decodeJwtPayload, isJwtExpired } from './jwt.util';

function base64UrlEncode(value: string): string {
  const bytes = new TextEncoder().encode(value);
  let binary = '';
  bytes.forEach((byte) => {
    binary += String.fromCharCode(byte);
  });
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function makeToken(payload: Record<string, unknown>): string {
  const header = base64UrlEncode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const body = base64UrlEncode(JSON.stringify(payload));
  return `${header}.${body}.signature`;
}

function validPayload(overrides: Record<string, unknown> = {}): Record<string, unknown> {
  const nowSeconds = Math.floor(Date.now() / 1000);
  return {
    sub: '1',
    email: 'admin@speedoh.co.za',
    name: 'Nandi Mokoena',
    roles: ['admin'],
    iat: nowSeconds,
    exp: nowSeconds + 3600,
    ...overrides,
  };
}

function loginResponse(token: string): LoginResponse {
  return {
    token,
    tokenType: 'Bearer',
    expiresIn: 86400,
    expiresAt: new Date(Date.now() + 86400_000).toISOString(),
    user: {
      id: 1,
      name: 'Nandi Mokoena',
      email: 'admin@speedoh.co.za',
      roles: ['admin'],
    },
  };
}

describe('AuthService', () => {
  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  it('stores the token in localStorage and clears sessionStorage when remember is true', () => {
    const auth = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    const response = loginResponse(makeToken(validPayload()));
    sessionStorage.setItem(AUTH_TOKEN_STORAGE_KEY, 'stale-session-token');

    let received: LoginResponse | undefined;
    auth.login('admin@speedoh.co.za', 'Speedoh@123', true).subscribe((value) => (received = value));

    const request = httpMock.expectOne(`${environment.apiBaseUrl}/api/auth/login`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      email: 'admin@speedoh.co.za',
      password: 'Speedoh@123',
    });
    request.flush(response);

    expect(received).toEqual(response);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBe(response.token);
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBe(response.token);
    expect(auth.user()).toEqual(response.user);
    expect(auth.isAuthenticated()).toBe(true);
  });

  it('stores the token in sessionStorage and clears localStorage when remember is false', () => {
    const auth = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    const response = loginResponse(makeToken(validPayload({ sub: '9' })));
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, 'stale-local-token');

    auth.login('admin@speedoh.co.za', 'Speedoh@123', false).subscribe();

    httpMock.expectOne(`${environment.apiBaseUrl}/api/auth/login`).flush(response);

    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBe(response.token);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBe(response.token);
    expect(auth.user()).toEqual(response.user);
  });

  it('propagates login failures without storing state', () => {
    const auth = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    let receivedError: unknown;

    auth
      .login('admin@speedoh.co.za', 'wrong-password', false)
      .subscribe({ error: (error) => (receivedError = error) });

    httpMock
      .expectOne(`${environment.apiBaseUrl}/api/auth/login`)
      .flush(
        { title: 'Unauthorized', status: 401, detail: 'Invalid email or password' },
        { status: 401, statusText: 'Unauthorized' },
      );

    expect(receivedError).toBeInstanceOf(HttpErrorResponse);
    expect((receivedError as HttpErrorResponse).status).toBe(401);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBeNull();
    expect(auth.user()).toBeNull();
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('restores the localStorage token before the sessionStorage token', () => {
    const localToken = makeToken(
      validPayload({ sub: '7', name: 'Local Admin', email: 'local@speedoh.co.za' }),
    );
    const sessionToken = makeToken(
      validPayload({ sub: '8', name: 'Session Admin', email: 'session@speedoh.co.za' }),
    );
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, localToken);
    sessionStorage.setItem(AUTH_TOKEN_STORAGE_KEY, sessionToken);

    const auth = TestBed.inject(AuthService);

    expect(auth.token()).toBe(localToken);
    expect(auth.user()).toEqual({
      id: 7,
      name: 'Local Admin',
      email: 'local@speedoh.co.za',
      roles: ['admin'],
    });
    expect(auth.isAuthenticated()).toBe(true);
  });

  it('falls back to sessionStorage when localStorage has no token', () => {
    const sessionToken = makeToken(validPayload({ sub: '8', name: 'Session Admin' }));
    sessionStorage.setItem(AUTH_TOKEN_STORAGE_KEY, sessionToken);

    const auth = TestBed.inject(AuthService);

    expect(auth.token()).toBe(sessionToken);
    expect(auth.user()?.id).toBe(8);
    expect(auth.user()?.name).toBe('Session Admin');
  });

  it('clears an invalid localStorage token and falls back to a valid session token', () => {
    const sessionToken = makeToken(validPayload({ sub: '8' }));
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, 'not-a-jwt');
    sessionStorage.setItem(AUTH_TOKEN_STORAGE_KEY, sessionToken);

    const auth = TestBed.inject(AuthService);

    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBe(sessionToken);
  });

  it.each([
    ['expired', () => makeToken(validPayload({ exp: Math.floor(Date.now() / 1000) - 10 }))],
    ['malformed base64', () => 'header.!!!.signature'],
    ['malformed JSON', () => `${base64UrlEncode('{}')}.${base64UrlEncode('{not-json')}.signature`],
    [
      'missing exp',
      () => makeToken({ sub: '1', email: 'admin@speedoh.co.za', name: 'Admin', roles: ['admin'] }),
    ],
    [
      'missing sub',
      () =>
        makeToken({
          email: 'admin@speedoh.co.za',
          name: 'Admin',
          roles: ['admin'],
          exp: Math.floor(Date.now() / 1000) + 3600,
        }),
    ],
  ])('clears a %s token from storage', (_label, buildToken) => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, buildToken());

    const auth = TestBed.inject(AuthService);

    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBeNull();
    expect(auth.user()).toBeNull();
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('clears both storages and signals on logout', () => {
    const token = makeToken(validPayload());
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    const auth = TestBed.inject(AuthService);
    expect(auth.isAuthenticated()).toBe(true);
    expect(auth.isAdmin()).toBe(true);

    auth.logout();

    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBeNull();
    expect(auth.user()).toBeNull();
    expect(auth.isAuthenticated()).toBe(false);
    expect(auth.isAdmin()).toBe(false);
  });

  describe('isAdmin', () => {
    it('returns false when no token is stored', () => {
      const auth = TestBed.inject(AuthService);

      expect(auth.isAdmin()).toBe(false);
    });

    it.each([
      ['lowercase admin', ['admin']],
      ['uppercase admin', ['ADMIN']],
      ['mixed case admin', ['Admin']],
      ['trimmed admin', [' admin ']],
      ['mixed roles', ['driver', 'admin']],
    ])('returns true for %s', (_label, roles) => {
      localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(validPayload({ roles })));

      const auth = TestBed.inject(AuthService);

      expect(auth.isAdmin()).toBe(true);
    });

    it.each([
      ['driver', ['driver']],
      ['customer', ['customer']],
      ['driver and customer', ['driver', 'customer']],
      ['empty roles', []],
      ['missing roles', undefined],
    ])('returns false for %s', (_label, roles) => {
      localStorage.setItem(
        AUTH_TOKEN_STORAGE_KEY,
        makeToken(validPayload({ roles: roles === undefined ? undefined : roles })),
      );

      const auth = TestBed.inject(AuthService);

      expect(auth.isAdmin()).toBe(false);
      expect(auth.isAuthenticated()).toBe(true);
    });

    it('restores an admin session from sessionStorage', () => {
      sessionStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(validPayload()));

      const auth = TestBed.inject(AuthService);

      expect(auth.isAdmin()).toBe(true);
    });

    it('returns false after logout clears an admin session', () => {
      localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(validPayload()));
      const auth = TestBed.inject(AuthService);

      auth.logout();

      expect(auth.isAdmin()).toBe(false);
    });
  });

  describe('hasAdminRole', () => {
    it('matches admin case-insensitively across mixed roles', () => {
      expect(hasAdminRole(['admin'])).toBe(true);
      expect(hasAdminRole(['ADMIN'])).toBe(true);
      expect(hasAdminRole(['driver', 'Admin'])).toBe(true);
      expect(hasAdminRole([' admin '])).toBe(true);
    });

    it('rejects non-admin, empty, and malformed role lists', () => {
      expect(hasAdminRole(['driver', 'customer'])).toBe(false);
      expect(hasAdminRole([])).toBe(false);
      expect(hasAdminRole(null)).toBe(false);
      expect(hasAdminRole(undefined)).toBe(false);
      expect(hasAdminRole('admin' as unknown as string[])).toBe(false);
      expect(hasAdminRole([7] as unknown as string[])).toBe(false);
    });
  });

  it('deduplicates session-expired handling and resets after a successful login', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(validPayload()));
    const auth = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);

    expect(auth.handleSessionExpired()).toBe(true);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBeNull();
    expect(auth.user()).toBeNull();
    expect(auth.handleSessionExpired()).toBe(false);

    const response = loginResponse(makeToken(validPayload()));
    auth.login('admin@speedoh.co.za', 'Speedoh@123', true).subscribe();
    httpMock.expectOne(`${environment.apiBaseUrl}/api/auth/login`).flush(response);

    expect(auth.handleSessionExpired()).toBe(true);
  });

  it('decodes base64url JWT payloads with UTF-8 claims and maps sub to a numeric id', () => {
    const exp = Math.floor(Date.now() / 1000) + 3600;
    const payload = {
      sub: '42',
      email: 'admin@speedoh.co.za',
      name: 'Zoë ~~~ ??? >>>',
      roles: ['admin', 7],
      iat: 1,
      exp,
    };
    const body = base64UrlEncode(JSON.stringify(payload));
    expect(body).toContain('-');
    expect(body).toContain('_');
    const token = `${base64UrlEncode('{"alg":"RS256","typ":"JWT"}')}.${body}.signature`;

    const decoded = decodeJwtPayload(token);

    expect(decoded).toEqual({
      sub: '42',
      email: 'admin@speedoh.co.za',
      name: 'Zoë ~~~ ??? >>>',
      roles: ['admin'],
      iat: 1,
      exp,
    });
    expect(isJwtExpired(decoded!, Date.now())).toBe(false);
    expect(isJwtExpired(decoded!, (exp + 1) * 1000)).toBe(true);

    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    const auth = TestBed.inject(AuthService);
    expect(auth.user()).toEqual({
      id: 42,
      name: 'Zoë ~~~ ??? >>>',
      email: 'admin@speedoh.co.za',
      roles: ['admin'],
    });
    expect(auth.isAuthenticated()).toBe(true);
  });

  it('decodes base64url payloads without padding', () => {
    const token = makeToken({
      sub: '3',
      email: 'admin@speedoh.co.za',
      name: 'Ab',
      roles: ['admin'],
      exp: Math.floor(Date.now() / 1000) + 3600,
    });
    const segment = token.split('.')[1];
    expect(segment.length % 4).not.toBe(0);

    expect(decodeJwtPayload(token)?.name).toBe('Ab');
  });
});
