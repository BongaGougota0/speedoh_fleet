export const AUTH_TOKEN_STORAGE_KEY = 'speedoh.auth.token';
export const ADMIN_ROLE = 'admin';

export function hasAdminRole(roles: readonly string[] | null | undefined): boolean {
  if (!Array.isArray(roles)) return false;
  return roles.some((role) => typeof role === 'string' && role.trim().toLowerCase() === ADMIN_ROLE);
}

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
