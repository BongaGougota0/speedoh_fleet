import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { environment } from '../environments/environment';
import { App } from './app';
import { routes } from './app.routes';
import { AUTH_TOKEN_STORAGE_KEY } from './core/auth/auth.models';
import { authGuard } from './core/auth/auth.guard';
import { authInterceptor } from './core/auth/auth.interceptor';
import { AuthService } from './core/auth/auth.service';
import { FakeWebSocket } from './core/chat/testing/fake-websocket';
import { PresenceSocketService } from './core/presence/presence-socket.service';
import { PresenceStore } from './core/presence/presence.store';

const PRESENCE_TICKETS_URL = `${environment.apiBaseUrl}/api/presence/tickets`;
const CONVERSATIONS_URL = `${environment.apiBaseUrl}/api/chat/conversations`;

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

vi.mock('leaflet', () => ({
  map: vi.fn(),
  tileLayer: vi.fn(),
}));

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

describe('App', () => {
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  it('should create the app', () => {
    const fixture = TestBed.createComponent(App);
    const app = fixture.componentInstance;
    expect(app).toBeTruthy();
  });

  it('should render the router outlet', async () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('router-outlet')).not.toBeNull();
  });

  it('should configure the expected routes and titles', () => {
    expect(routes.map((route) => route.path)).toEqual([
      '',
      'login',
      'orders',
      'fleet',
      'chat',
      'live-tracking',
      '**',
    ]);
    expect(routes.find((route) => route.path === '')?.title).toBe(
      'Speedoh Fleet | Moving Made Fast & Reliable',
    );
    expect(routes.find((route) => route.path === 'login')?.title).toBe('Log in | Speedoh Fleet');
    expect(routes.find((route) => route.path === 'orders')?.title).toBe('Orders | Speedoh Admin');
    expect(routes.find((route) => route.path === 'fleet')?.title).toBe('Vehicles | Speedoh Admin');
    expect(routes.find((route) => route.path === 'chat')?.title).toBe('Chat | Speedoh Admin');
    expect(routes.find((route) => route.path === 'live-tracking')?.title).toBe(
      'Live tracking | Speedoh Admin',
    );
    expect(routes.find((route) => route.path === '**')?.redirectTo).toBe('');
  });

  it('should guard admin pages while leaving public routes open', () => {
    expect(routes.find((route) => route.path === 'orders')?.canActivate).toEqual([authGuard]);
    expect(routes.find((route) => route.path === 'fleet')?.canActivate).toEqual([authGuard]);
    expect(routes.find((route) => route.path === 'chat')?.canActivate).toEqual([authGuard]);
    expect(routes.find((route) => route.path === 'live-tracking')?.canActivate).toEqual([
      authGuard,
    ]);
    expect(routes.find((route) => route.path === '')?.canActivate).toBeUndefined();
    expect(routes.find((route) => route.path === 'login')?.canActivate).toBeUndefined();
    expect(routes.find((route) => route.path === '**')?.canActivate).toBeUndefined();
  });

  it('starts presence for an authenticated admin and stops it when the token clears', async () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    const store = TestBed.inject(PresenceStore);
    const startSpy = vi.spyOn(store, 'start').mockImplementation(() => {});
    const stopSpy = vi.spyOn(store, 'stop').mockImplementation(() => {});
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(startSpy).toHaveBeenCalledTimes(1);
    expect(stopSpy).not.toHaveBeenCalled();

    TestBed.inject(AuthService).logout();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(stopSpy).toHaveBeenCalled();
  });

  it('does not start presence without an authenticated admin token', async () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken({ roles: ['customer'] }));
    const store = TestBed.inject(PresenceStore);
    const startSpy = vi.spyOn(store, 'start').mockImplementation(() => {});
    const stopSpy = vi.spyOn(store, 'stop').mockImplementation(() => {});
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(startSpy).not.toHaveBeenCalled();
    expect(stopSpy).toHaveBeenCalled();
  });

  it('stops presence when the app root is destroyed', async () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    const store = TestBed.inject(PresenceStore);
    vi.spyOn(store, 'start').mockImplementation(() => {});
    const stopSpy = vi.spyOn(store, 'stop').mockImplementation(() => {});
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();
    stopSpy.mockClear();

    fixture.destroy();

    expect(stopSpy).toHaveBeenCalledTimes(1);
  });

  it('opens the presence socket and loads conversations for a restored admin session', async () => {
    vi.stubGlobal('WebSocket', FakeWebSocket);
    FakeWebSocket.reset();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();

    const ticketRequest = httpMock.expectOne(
      (request) => request.method === 'POST' && request.url === PRESENCE_TICKETS_URL,
    );
    expect(ticketRequest.request.body).toBeNull();
    const conversationsRequest = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === CONVERSATIONS_URL,
    );
    conversationsRequest.flush([]);
    ticketRequest.flush({ ticket: 'presence-ticket', expiresInSeconds: 30 });

    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(FakeWebSocket.instances[0].url).toContain('/presence?ticket=presence-ticket');
    FakeWebSocket.instances[0].simulateOpen();
    expect(TestBed.inject(PresenceSocketService).connectionState()).toBe('connected');

    TestBed.inject(AuthService).logout();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(FakeWebSocket.instances[0].closeCodes).toEqual([1000]);
    expect(TestBed.inject(PresenceSocketService).connectionState()).toBe('offline');
    expect(TestBed.inject(PresenceStore).conversations()).toEqual([]);
  });
});
