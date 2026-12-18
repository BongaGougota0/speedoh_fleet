import { JwtPayload } from './auth.models';

export function decodeJwtPayload(token: string): JwtPayload | null {
  const parts = token.split('.');
  if (parts.length !== 3) return null;

  try {
    let base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    const padding = base64.length % 4;
    if (padding > 0) {
      base64 += '='.repeat(4 - padding);
    }
    const binary = atob(base64);
    const bytes = new Uint8Array(binary.length);
    for (let index = 0; index < binary.length; index++) {
      bytes[index] = binary.charCodeAt(index);
    }
    const parsed: unknown = JSON.parse(new TextDecoder().decode(bytes));
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return null;
    }
    const raw = parsed as Record<string, unknown>;
    const sub = raw['sub'];
    const exp = raw['exp'];
    if (
      (typeof sub !== 'string' && typeof sub !== 'number') ||
      String(sub).length === 0 ||
      typeof exp !== 'number' ||
      !Number.isFinite(exp)
    ) {
      return null;
    }
    const email = typeof raw['email'] === 'string' ? raw['email'] : '';
    const name = typeof raw['name'] === 'string' ? raw['name'] : '';
    const rolesValue = raw['roles'];
    const roles = Array.isArray(rolesValue)
      ? rolesValue.filter((role): role is string => typeof role === 'string')
      : [];
    const iatValue = raw['iat'];
    const payload: JwtPayload = {
      sub: String(sub),
      email,
      name,
      roles,
      exp,
    };
    if (typeof iatValue === 'number' && Number.isFinite(iatValue)) {
      payload.iat = iatValue;
    }
    return payload;
  } catch {
    return null;
  }
}

export function isJwtExpired(payload: JwtPayload, nowMs = Date.now()): boolean {
  return payload.exp * 1000 <= nowMs;
}
