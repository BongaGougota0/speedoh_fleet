import { provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { AUTH_TOKEN_STORAGE_KEY } from './auth.models';
import { AuthService } from './auth.service';
import { customerRoleGuard, driverRoleGuard, roleGuard } from './role.guard';

function base64UrlEncode(value: string): string {
  const bytes = new TextEncoder().encode(value);
  let binary = '';
  bytes.forEach((byte) => {
    binary += String.fromCharCode(byte);
  });
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function makeToken(roles: unknown[]): string {
  const nowSeconds = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const payload = base64UrlEncode(
    JSON.stringify({
      sub: '5',
      email: 'user@speedoh.co.za',
      name: 'Portal User',
      roles,
      exp: nowSeconds + 3600,
    }),
  );
  return `${header}.${payload}.signature`;
}

describe('roleGuard', () => {
  let navigate: ReturnType<typeof vi.spyOn>;

  const runGuard = (guard: ReturnType<typeof roleGuard>) =>
    TestBed.runInInjectionContext(() =>
      guard({} as ActivatedRouteSnapshot, { url: '/client/orders' } as RouterStateSnapshot),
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

  it('allows a matching role case-insensitively', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(['CUSTOMER']));

    expect(runGuard(customerRoleGuard)).toBe(true);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('redirects unauthenticated users to /login', () => {
    expect(runGuard(customerRoleGuard)).toBe(false);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('redirects a driver visiting a client route to the driver home', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(['driver']));

    expect(runGuard(customerRoleGuard)).toBe(false);
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/driver/deliveries']);
  });

  it('redirects a customer visiting a driver route to the client home', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(['customer']));

    expect(runGuard(driverRoleGuard)).toBe(false);
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/client/orders']);
  });

  it('allows users with both portal roles onto either interface', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(['driver', 'customer']));

    expect(runGuard(customerRoleGuard)).toBe(true);
    expect(runGuard(driverRoleGuard)).toBe(true);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('logs out and redirects admin-only accounts without portal access', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(['admin']));
    const auth = TestBed.inject(AuthService);

    expect(runGuard(driverRoleGuard)).toBe(false);
    expect(auth.token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('logs out tokens with no roles and redirects to /login', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken([]));

    expect(runGuard(customerRoleGuard)).toBe(false);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('supports constructing a guard for an arbitrary role', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(['driver']));

    expect(runGuard(roleGuard('driver'))).toBe(true);
  });
});
