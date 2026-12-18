import { provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  Router,
  RouterStateSnapshot,
  provideRouter,
} from '@angular/router';
import { vi } from 'vitest';
import { AUTH_TOKEN_STORAGE_KEY } from './auth.models';
import { authGuard } from './auth.guard';

function base64UrlEncode(value: string): string {
  const bytes = new TextEncoder().encode(value);
  let binary = '';
  bytes.forEach((byte) => {
    binary += String.fromCharCode(byte);
  });
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function makeToken(overrides: Record<string, unknown> = {}): string {
  const nowSeconds = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const payload = base64UrlEncode(
    JSON.stringify({
      sub: '1',
      email: 'admin@speedoh.co.za',
      name: 'Nandi Mokoena',
      roles: ['admin'],
      exp: nowSeconds + 3600,
      ...overrides,
    }),
  );
  return `${header}.${payload}.signature`;
}

describe('authGuard', () => {
  let navigate: ReturnType<typeof vi.spyOn>;

  const runGuard = () =>
    TestBed.runInInjectionContext(() =>
      authGuard({} as ActivatedRouteSnapshot, { url: '/orders' } as RouterStateSnapshot),
    );

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient()],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  it('allows navigation with a valid non-expired admin token', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());

    expect(runGuard()).toBe(true);
    expect(navigate).not.toHaveBeenCalled();
  });

  it.each([
    ['uppercase', ['ADMIN']],
    ['mixed case', ['Admin']],
    ['mixed roles', ['driver', 'admin']],
  ])('allows navigation for an %s admin role token', (_label, roles) => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken({ roles }));

    expect(runGuard()).toBe(true);
    expect(navigate).not.toHaveBeenCalled();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).not.toBeNull();
  });

  it.each([
    ['driver', { roles: ['driver'] }],
    ['customer', { roles: ['customer'] }],
    ['empty roles', { roles: [] }],
    ['missing roles', { roles: undefined }],
  ])('clears the session and redirects for a valid %s token', (_label, overrides) => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(overrides));

    expect(runGuard()).toBe(false);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('redirects to /login when no token is stored', () => {
    expect(runGuard()).toBe(false);
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('clears and redirects when the stored token is expired', () => {
    localStorage.setItem(
      AUTH_TOKEN_STORAGE_KEY,
      makeToken({ exp: Math.floor(Date.now() / 1000) - 10 }),
    );

    expect(runGuard()).toBe(false);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('clears and redirects when the stored token is malformed', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, 'not-a-jwt');

    expect(runGuard()).toBe(false);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });
});
