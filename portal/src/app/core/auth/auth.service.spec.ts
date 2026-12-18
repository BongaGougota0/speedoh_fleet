import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY, LoginResponse } from './auth.models';
import { AuthService } from './auth.service';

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
    email: 'driver@speedoh.co.za',
    name: 'Lerato Mokoena',
    roles: ['driver'],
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
      name: 'Response Name',
      email: 'response@speedoh.co.za',
      roles: ['customer'],
    },
  };
}

const LOGIN_URL = `${environment.apiBaseUrl}/api/auth/login`;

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

  it('logs in, decodes user and roles from the JWT payload, and stores in localStorage when remember is true', () => {
    const auth = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    const token = makeToken(
      validPayload({
        sub: '7',
        name: 'Token Driver',
        email: 'token@speedoh.co.za',
        roles: ['driver'],
      }),
    );
    const response = loginResponse(token);
    sessionStorage.setItem(AUTH_TOKEN_STORAGE_KEY, 'stale-session-token');

    let received: LoginResponse | undefined;
    auth
      .login('driver@speedoh.co.za', 'Speedoh@123', true)
      .subscribe((value) => (received = value));

    const request = httpMock.expectOne(LOGIN_URL);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      email: 'driver@speedoh.co.za',
      password: 'Speedoh@123',
    });
    request.flush(response);

    expect(received).toEqual(response);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBe(token);
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBe(token);
    expect(auth.user()).toEqual({
      id: 7,
      name: 'Token Driver',
      email: 'token@speedoh.co.za',
      roles: ['driver'],
    });
    expect(auth.isAuthenticated()).toBe(true);
  });

  it('stores the token in sessionStorage and clears localStorage when remember is false', () => {
    const auth = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    const token = makeToken(validPayload({ sub: '9', roles: ['customer'] }));
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, 'stale-local-token');

    auth.login('client@speedoh.co.za', 'Speedoh@123', false).subscribe();
    httpMock.expectOne(LOGIN_URL).flush(loginResponse(token));

    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBe(token);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBe(token);
    expect(auth.user()?.roles).toEqual(['customer']);
  });

  it('falls back to the response user when the token payload cannot be decoded', () => {
    const auth = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    const response = loginResponse('not-a-jwt');

    auth.login('driver@speedoh.co.za', 'Speedoh@123', false).subscribe();
    httpMock.expectOne(LOGIN_URL).flush(response);

    expect(auth.user()).toEqual(response.user);
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBe('not-a-jwt');
  });

  it('propagates login failures without storing state', () => {
    const auth = TestBed.inject(AuthService);
    const httpMock = TestBed.inject(HttpTestingController);
    let receivedError: unknown;

    auth
      .login('driver@speedoh.co.za', 'wrong-password', false)
      .subscribe({ error: (error) => (receivedError = error) });

    httpMock
      .expectOne(LOGIN_URL)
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
      validPayload({ sub: '7', name: 'Local Driver', email: 'local@speedoh.co.za' }),
    );
    const sessionToken = makeToken(
      validPayload({ sub: '8', name: 'Session Driver', email: 'session@speedoh.co.za' }),
    );
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, localToken);
    sessionStorage.setItem(AUTH_TOKEN_STORAGE_KEY, sessionToken);

    const auth = TestBed.inject(AuthService);

    expect(auth.token()).toBe(localToken);
    expect(auth.user()).toEqual({
      id: 7,
      name: 'Local Driver',
      email: 'local@speedoh.co.za',
      roles: ['driver'],
    });
    expect(auth.isAuthenticated()).toBe(true);
  });

  it('falls back to sessionStorage when localStorage has no token', () => {
    const sessionToken = makeToken(validPayload({ sub: '8', name: 'Session Driver' }));
    sessionStorage.setItem(AUTH_TOKEN_STORAGE_KEY, sessionToken);

    const auth = TestBed.inject(AuthService);

    expect(auth.token()).toBe(sessionToken);
    expect(auth.user()?.id).toBe(8);
    expect(auth.user()?.name).toBe('Session Driver');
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
      () =>
        makeToken({ sub: '1', email: 'driver@speedoh.co.za', name: 'Driver', roles: ['driver'] }),
    ],
    [
      'missing sub',
      () =>
        makeToken({
          email: 'driver@speedoh.co.za',
          name: 'Driver',
          roles: ['driver'],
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

  it('checks roles case-insensitively and resolves portal home with driver precedence', () => {
    localStorage.setItem(
      AUTH_TOKEN_STORAGE_KEY,
      makeToken(validPayload({ roles: ['DRIVER', 'Customer'] })),
    );

    const auth = TestBed.inject(AuthService);

    expect(auth.hasRole('driver')).toBe(true);
    expect(auth.hasRole('customer')).toBe(true);
    expect(auth.hasRole('admin')).toBe(false);
    expect(auth.portalHome()).toBe('/driver/deliveries');
  });

  it('returns the client home for customer-only roles', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(validPayload({ roles: ['customer'] })));

    const auth = TestBed.inject(AuthService);

    expect(auth.portalHome()).toBe('/client/orders');
    expect(auth.hasRole('driver')).toBe(false);
  });

  it('returns no portal home for admin-only roles', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(validPayload({ roles: ['admin'] })));

    const auth = TestBed.inject(AuthService);

    expect(auth.portalHome()).toBeNull();
    expect(auth.hasRole('admin')).toBe(true);
  });

  it('clears both storages and signals on logout', () => {
    const token = makeToken(validPayload());
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    const auth = TestBed.inject(AuthService);
    expect(auth.isAuthenticated()).toBe(true);

    auth.logout();

    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBeNull();
    expect(auth.user()).toBeNull();
    expect(auth.isAuthenticated()).toBe(false);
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
    auth.login('driver@speedoh.co.za', 'Speedoh@123', true).subscribe();
    httpMock.expectOne(LOGIN_URL).flush(response);

    expect(auth.handleSessionExpired()).toBe(true);
  });
});
