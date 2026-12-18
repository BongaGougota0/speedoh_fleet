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

describe('jwt utilities', () => {
  it('decodes a base64url payload with UTF-8 claims and filters string roles', () => {
    const exp = Math.floor(Date.now() / 1000) + 3600;
    const token = makeToken({
      sub: '42',
      email: 'driver@speedoh.co.za',
      name: 'Zoë ~~~ ??? >>>',
      roles: ['driver', 7, null, 'customer'],
      iat: 1,
      exp,
    });

    expect(decodeJwtPayload(token)).toEqual({
      sub: '42',
      email: 'driver@speedoh.co.za',
      name: 'Zoë ~~~ ??? >>>',
      roles: ['driver', 'customer'],
      iat: 1,
      exp,
    });
  });

  it('accepts numeric sub claims and missing optional claims', () => {
    const exp = Math.floor(Date.now() / 1000) + 3600;
    const token = makeToken({ sub: 9, exp });

    const decoded = decodeJwtPayload(token);

    expect(decoded).toEqual({
      sub: '9',
      email: '',
      name: '',
      roles: [],
      exp,
    });
    expect(decoded?.iat).toBeUndefined();
  });

  it.each([
    ['not-a-jwt', 'two parts'],
    ['header.signature', 'missing payload'],
    ['header.!!!.signature', 'malformed base64'],
    [`${base64UrlEncode('{}')}.${base64UrlEncode('{not-json')}.signature`, 'malformed JSON'],
    [`${base64UrlEncode('{}')}.${base64UrlEncode('[]')}.signature`, 'array payload'],
    [
      makeToken({ email: 'a@b.c', roles: ['driver'], exp: Math.floor(Date.now() / 1000) + 3600 }),
      'missing sub',
    ],
    [makeToken({ sub: '1', roles: ['driver'] }), 'missing exp'],
    [makeToken({ sub: '1', exp: 'later' }), 'non-numeric exp'],
  ])('returns null for an invalid token (%s)', (token) => {
    expect(decodeJwtPayload(token)).toBeNull();
  });

  it('detects expired payloads using the exp claim in milliseconds', () => {
    const payload = {
      sub: '1',
      email: '',
      name: '',
      roles: [],
      exp: 1000,
    };

    expect(isJwtExpired(payload, 999_999)).toBe(false);
    expect(isJwtExpired(payload, 1_000_000)).toBe(true);
    expect(isJwtExpired(payload, 1_000_001)).toBe(true);
  });
});
