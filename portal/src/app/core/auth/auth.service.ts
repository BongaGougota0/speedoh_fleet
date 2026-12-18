import { Injectable, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, tap } from 'rxjs';
import { environment } from '../../../environments/environment';
import {
  AUTH_TOKEN_STORAGE_KEY,
  AuthenticatedUser,
  JwtPayload,
  LoginRequest,
  LoginResponse,
  PortalHome,
  hasRole,
  portalHomeForRoles,
} from './auth.models';
import { decodeJwtPayload, isJwtExpired } from './jwt.util';

interface StoredSession {
  token: string;
  user: AuthenticatedUser;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly tokenState = signal<string | null>(null);
  private readonly userState = signal<AuthenticatedUser | null>(null);
  private sessionExpiredHandled = false;

  readonly token = this.tokenState.asReadonly();
  readonly user = this.userState.asReadonly();

  constructor() {
    this.restoreSession();
  }

  login(email: string, password: string, remember: boolean): Observable<LoginResponse> {
    const body: LoginRequest = { email, password };
    return this.http
      .post<LoginResponse>(`${environment.apiBaseUrl}/api/auth/login`, body)
      .pipe(
        tap((response) => {
          const user = this.userFromToken(response.token) ?? response.user ?? this.emptyUser();
          this.persistSession(response.token, remember, user);
          this.sessionExpiredHandled = false;
        }),
      );
  }

  logout(): void {
    this.clearSession();
    this.sessionExpiredHandled = false;
  }

  isAuthenticated(): boolean {
    const token = this.tokenState();
    if (!token) return false;
    const payload = decodeJwtPayload(token);
    if (!payload || isJwtExpired(payload)) {
      this.clearSession();
      return false;
    }
    return true;
  }

  hasRole(role: string): boolean {
    return hasRole(this.userState()?.roles, role);
  }

  portalHome(): PortalHome | null {
    return portalHomeForRoles(this.userState()?.roles);
  }

  /** Returns true only for the first caller of the current session-expiry flow. */
  handleSessionExpired(): boolean {
    this.clearSession();
    if (this.sessionExpiredHandled) return false;
    this.sessionExpiredHandled = true;
    return true;
  }

  private restoreSession(): void {
    const local = this.readValidSession(localStorage);
    if (local) {
      this.tokenState.set(local.token);
      this.userState.set(local.user);
      return;
    }
    const session = this.readValidSession(sessionStorage);
    if (session) {
      this.tokenState.set(session.token);
      this.userState.set(session.user);
    }
  }

  private readValidSession(storage: Storage): StoredSession | null {
    const token = this.readStorage(storage, AUTH_TOKEN_STORAGE_KEY);
    if (!token) return null;
    const payload = decodeJwtPayload(token);
    if (!payload || isJwtExpired(payload)) {
      this.removeStorage(storage, AUTH_TOKEN_STORAGE_KEY);
      return null;
    }
    return { token, user: this.userFromPayload(payload) };
  }

  private persistSession(token: string, remember: boolean, user: AuthenticatedUser): void {
    const target = remember ? localStorage : sessionStorage;
    const other = remember ? sessionStorage : localStorage;
    this.writeStorage(target, AUTH_TOKEN_STORAGE_KEY, token);
    this.removeStorage(other, AUTH_TOKEN_STORAGE_KEY);
    this.tokenState.set(token);
    this.userState.set(user);
  }

  private clearSession(): void {
    this.removeStorage(localStorage, AUTH_TOKEN_STORAGE_KEY);
    this.removeStorage(sessionStorage, AUTH_TOKEN_STORAGE_KEY);
    this.tokenState.set(null);
    this.userState.set(null);
  }

  private userFromToken(token: string): AuthenticatedUser | null {
    const payload = decodeJwtPayload(token);
    return payload ? this.userFromPayload(payload) : null;
  }

  private userFromPayload(payload: JwtPayload): AuthenticatedUser {
    const numericId = Number(payload.sub);
    return {
      id: Number.isFinite(numericId) ? numericId : 0,
      name: payload.name,
      email: payload.email,
      roles: payload.roles,
    };
  }

  private emptyUser(): AuthenticatedUser {
    return { id: 0, name: '', email: '', roles: [] };
  }

  private readStorage(storage: Storage, key: string): string | null {
    try {
      return storage.getItem(key);
    } catch {
      return null;
    }
  }

  private writeStorage(storage: Storage, key: string, value: string): void {
    try {
      storage.setItem(key, value);
    } catch {
      // Storage can be blocked or full; keep the in-memory session working.
    }
  }

  private removeStorage(storage: Storage, key: string): void {
    try {
      storage.removeItem(key);
    } catch {
      // Storage can be blocked; nothing to clean up in that case.
    }
  }
}
