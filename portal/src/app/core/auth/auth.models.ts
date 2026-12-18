export const AUTH_TOKEN_STORAGE_KEY = 'speedoh.auth.token';
export const DRIVER_ROLE = 'driver';
export const CUSTOMER_ROLE = 'customer';
export const PORTAL_ACCESS_DENIED_TOAST =
  'This account does not have portal access. Please use the admin console.';

export type PortalHome = '/driver/deliveries' | '/client/orders';

export interface AuthenticatedUser {
  id: number;
  name: string;
  email: string;
  roles: string[];
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface LoginResponse {
  token: string;
  tokenType: string;
  expiresIn: number;
  expiresAt: string;
  user: AuthenticatedUser;
}

export interface JwtPayload {
  sub: string;
  email: string;
  name: string;
  roles: string[];
  iat?: number;
  exp: number;
}

export function hasRole(roles: readonly string[] | null | undefined, role: string): boolean {
  if (!Array.isArray(roles)) return false;
  const expected = role.trim().toLowerCase();
  return roles.some(
    (value) => typeof value === 'string' && value.trim().toLowerCase() === expected,
  );
}

export function portalHomeForRoles(
  roles: readonly string[] | null | undefined,
): PortalHome | null {
  if (hasRole(roles, DRIVER_ROLE)) return '/driver/deliveries';
  if (hasRole(roles, CUSTOMER_ROLE)) return '/client/orders';
  return null;
}
