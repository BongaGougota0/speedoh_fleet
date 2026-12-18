import {
  HttpClient,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from './auth.models';
import { AuthService } from './auth.service';
import { authInterceptor } from './auth.interceptor';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

function base64UrlEncode(value: string): string {
  const bytes = new TextEncoder().encode(value);
  let binary = '';
  bytes.forEach((byte) => {
    binary += String.fromCharCode(byte);
  });
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function makeToken(): string {
  const nowSeconds = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const payload = base64UrlEncode(
    JSON.stringify({
      sub: '1',
      email: 'driver@speedoh.co.za',
      name: 'Lerato Mokoena',
      roles: ['driver'],
      exp: nowSeconds + 3600,
    }),
  );
  return `${header}.${payload}.signature`;
}

const ORDERS_URL = `${environment.apiBaseUrl}/api/driver/orders`;
const LOCATION_URL = `${environment.apiBaseUrl}/api/driver/location`;
const LOGIN_URL = `${environment.apiBaseUrl}/api/auth/login`;

describe('authInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: typeof Swal.fire;

  beforeEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fire = vi.mocked(Swal.fire);
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify();
  });

  it('attaches a Bearer token to backend API requests when a token exists', () => {
    const token = makeToken();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);

    let received: unknown;
    http.get(ORDERS_URL).subscribe((value) => (received = value));
    const request = httpMock.expectOne(ORDERS_URL);

    expect(request.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    request.flush({ ok: true });
    expect(received).toEqual({ ok: true });
  });

  it('omits the Authorization header when no token is stored', () => {
    http.get(ORDERS_URL).subscribe();
    const request = httpMock.expectOne(ORDERS_URL);

    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush({});
  });

  it('does not attach the token to non-backend URLs', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    http.get('https://example.com/data').subscribe();
    const request = httpMock.expectOne('https://example.com/data');

    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush({});
  });

  it('keeps multipart FormData bodies and leaves Content-Type unset for the browser', () => {
    const token = makeToken();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    const body = new FormData();
    body.append('order', new Blob(['{}'], { type: 'application/json' }));

    http.post(LOCATION_URL, body).subscribe();
    const request = httpMock.expectOne(LOCATION_URL);

    expect(request.request.body).toBeInstanceOf(FormData);
    expect(request.request.headers.has('Content-Type')).toBe(false);
    expect(request.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    request.flush({});
  });

  it('clears auth, shows one session-expired toast, navigates to /login, and propagates 401', () => {
    const token = makeToken();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    let receivedError: unknown;

    http.get(ORDERS_URL).subscribe({ error: (error) => (receivedError = error) });
    const request = httpMock.expectOne(ORDERS_URL);
    request.flush(
      { title: 'Unauthorized', status: 401, detail: 'Invalid or expired token' },
      { status: 401, statusText: 'Unauthorized' },
    );

    expect(receivedError).toBeInstanceOf(HttpErrorResponse);
    expect((receivedError as HttpErrorResponse).status).toBe(401);
    expect(TestBed.inject(AuthService).token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        position: 'top-end',
        icon: 'warning',
        titleText: 'Your session has expired. Please log in again.',
        showConfirmButton: false,
        timerProgressBar: true,
      }),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('does not run the session-expired flow for a 401 from the login request', () => {
    const token = makeToken();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    let receivedError: unknown;

    http
      .post(LOGIN_URL, { email: 'driver@speedoh.co.za', password: 'wrong' })
      .subscribe({ error: (error) => (receivedError = error) });
    const request = httpMock.expectOne(LOGIN_URL);
    request.flush(
      { title: 'Unauthorized', status: 401, detail: 'Invalid email or password' },
      { status: 401, statusText: 'Unauthorized' },
    );

    expect(receivedError).toBeInstanceOf(HttpErrorResponse);
    expect(fire).not.toHaveBeenCalled();
    expect(navigate).not.toHaveBeenCalled();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBe(token);
    expect(TestBed.inject(AuthService).token()).toBe(token);
  });

  it('deduplicates concurrent 401 responses into a single toast and redirect', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    const errors: unknown[] = [];

    http.get(ORDERS_URL).subscribe({ error: (error) => errors.push(error) });
    http.get(LOCATION_URL).subscribe({ error: (error) => errors.push(error) });
    const first = httpMock.expectOne(ORDERS_URL);
    const second = httpMock.expectOne(LOCATION_URL);

    first.flush(
      { detail: 'Invalid or expired token' },
      { status: 401, statusText: 'Unauthorized' },
    );
    second.flush(
      { detail: 'Invalid or expired token' },
      { status: 401, statusText: 'Unauthorized' },
    );

    expect(errors).toHaveLength(2);
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'warning',
        titleText: 'Your session has expired. Please log in again.',
      }),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('propagates non-401 errors without clearing auth, toasting, or navigating', () => {
    const token = makeToken();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    let receivedError: unknown;

    http.get(ORDERS_URL).subscribe({ error: (error) => (receivedError = error) });
    const request = httpMock.expectOne(ORDERS_URL);
    request.flush(
      { title: 'Internal Server Error', status: 500, detail: 'Boom' },
      { status: 500, statusText: 'Internal Server Error' },
    );

    expect(receivedError).toBeInstanceOf(HttpErrorResponse);
    expect((receivedError as HttpErrorResponse).status).toBe(500);
    expect(fire).not.toHaveBeenCalled();
    expect(navigate).not.toHaveBeenCalled();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBe(token);
    expect(TestBed.inject(AuthService).token()).toBe(token);
  });
});
