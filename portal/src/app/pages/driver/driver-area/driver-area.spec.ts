import { Component } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, RouterOutlet, Routes, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from '../../../core/auth/auth.models';
import { AuthService } from '../../../core/auth/auth.service';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import { ConversationResponse } from '../../../core/chat/chat.models';
import { PresenceSocketService } from '../../../core/presence/presence-socket.service';
import { PresenceStore } from '../../../core/presence/presence.store';
import {
  BROADCAST_INTERVAL_MS,
  DriverArea,
  LOCATION_REQUIRED_TOAST,
  LOCATION_TRANSIENT_TOAST,
  PERMISSION_DENIED,
  POSITION_OPTIONS,
  RETRY_DELAY_MS,
} from './driver-area';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const LOCATION_URL = `${environment.apiBaseUrl}/api/driver/location`;
const PRESENCE_TICKETS_URL = `${environment.apiBaseUrl}/api/presence/tickets`;
const CONVERSATIONS_URL = `${environment.apiBaseUrl}/api/chat/conversations`;
const WS_BASE = environment.apiBaseUrl.replace(/^http/, 'ws');

class FakeWebSocket {
  static instances: FakeWebSocket[] = [];

  readonly url: string;
  readyState = 0;
  onopen: ((event: Event) => void) | null = null;
  onmessage: ((event: MessageEvent<string>) => void) | null = null;
  onerror: ((event: Event) => void) | null = null;
  onclose: ((event: CloseEvent) => void) | null = null;
  readonly send = vi.fn((_data: string): void => undefined);
  readonly close = vi.fn((code?: number, _reason?: string): void => {
    this.readyState = 3;
  });

  constructor(url: string) {
    this.url = url;
    FakeWebSocket.instances.push(this);
  }

  static last(): FakeWebSocket {
    const socket = FakeWebSocket.instances.at(-1);
    if (!socket) throw new Error('No WebSocket was created');
    return socket;
  }

  emitOpen(): void {
    this.readyState = 1;
    this.onopen?.(new Event('open'));
  }

  emitMessage(raw: string): void {
    this.onmessage?.({ data: raw } as MessageEvent<string>);
  }
}

function conversation(overrides: Partial<ConversationResponse> = {}): ConversationResponse {
  return {
    roomId: 'o42a1d3',
    orderId: 42,
    orderCode: 'SH0042',
    orderStatus: 'pending',
    deliveryStatus: 'pending',
    counterpart: { userId: 1, name: 'Anele Dlamini', role: 'admin' },
    lastMessagePreview: 'On my way',
    lastMessageAt: '2026-12-18T10:00:00.000Z',
    counterpartOnline: true,
    createdAt: '2026-12-18T09:00:00.000Z',
    ...overrides,
  };
}

@Component({
  selector: 'app-test-driver-child',
  template: '<p>child</p>',
})
class TestDriverChild {}

@Component({
  selector: 'app-test-driver-host',
  imports: [RouterOutlet],
  template: '<router-outlet></router-outlet>',
})
class TestDriverHost {}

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
      sub: '7',
      email: 'lerato@speedoh.co.za',
      name: 'Lerato Mokoena',
      roles: ['driver'],
      exp: nowSeconds + 3600,
    }),
  );
  return `${header}.${payload}.signature`;
}

function position(latitude: number, longitude: number): GeolocationPosition {
  return {
    coords: {
      latitude,
      longitude,
      accuracy: 5,
      altitude: null,
      altitudeAccuracy: null,
      heading: null,
      speed: null,
    },
    timestamp: 1,
  } as GeolocationPosition;
}

function geoError(code: number): GeolocationPositionError {
  return {
    code,
    message: 'Location error',
    PERMISSION_DENIED: 1,
    POSITION_UNAVAILABLE: 2,
    TIMEOUT: 3,
  } as GeolocationPositionError;
}

describe('DriverArea', () => {
  let fixture: ComponentFixture<unknown> | undefined;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: ReturnType<typeof vi.fn>;
  let getCurrentPosition: ReturnType<typeof vi.fn>;
  let watchPosition: ReturnType<typeof vi.fn>;
  let clearWatch: ReturnType<typeof vi.fn>;
  let watchSuccess: PositionCallback | undefined;
  let watchError: PositionErrorCallback | undefined;
  let originalGeolocation: PropertyDescriptor | undefined;

  beforeEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    FakeWebSocket.instances = [];
    vi.stubGlobal('WebSocket', FakeWebSocket);
    originalGeolocation = Object.getOwnPropertyDescriptor(navigator, 'geolocation');
    watchSuccess = undefined;
    watchError = undefined;
    getCurrentPosition = vi.fn();
    watchPosition = vi.fn((success: PositionCallback, error?: PositionErrorCallback | null) => {
      watchSuccess = success;
      watchError = error ?? undefined;
      return 77;
    });
    clearWatch = vi.fn();
    Object.defineProperty(navigator, 'geolocation', {
      value: { getCurrentPosition, watchPosition, clearWatch },
      configurable: true,
      writable: true,
    });
    fire = vi.mocked(Swal.fire) as unknown as ReturnType<typeof vi.fn>;
  });

  afterEach(() => {
    try {
      fixture?.destroy();
    } catch {
      // Fixture may already be destroyed by the test.
    }
    if (vi.isFakeTimers()) {
      vi.clearAllTimers();
      vi.useRealTimers();
    }
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    localStorage.clear();
    sessionStorage.clear();
    if (originalGeolocation) {
      Object.defineProperty(navigator, 'geolocation', originalGeolocation);
    } else {
      delete (navigator as unknown as { geolocation?: unknown }).geolocation;
    }
    httpMock.verify({ ignoreCancelled: true });
  });

  const seedToken = (): string => {
    const token = makeToken();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    return token;
  };

  const succeedWith = (latitude = -33.123456789, longitude = 151.987654321): void => {
    getCurrentPosition.mockImplementation((success: PositionCallback) =>
      success(position(latitude, longitude)),
    );
  };

  const failWith = (code: number): void => {
    getCurrentPosition.mockImplementation(
      (_success: PositionCallback, error: PositionErrorCallback) => error(geoError(code)),
    );
  };

  const setup = async (routes: Routes = []): Promise<void> => {
    await TestBed.configureTestingModule({
      imports: [DriverArea],
      providers: [
        provideRouter(routes),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  };

  const createArea = async (): Promise<void> => {
    await setup();
    fixture = TestBed.createComponent(DriverArea);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  };

  const initialPut = () =>
    httpMock.expectOne((request) => request.method === 'PUT' && request.url === LOCATION_URL);

  const presenceTicketRequest = () =>
    httpMock.expectOne(
      (request) => request.method === 'POST' && request.url === PRESENCE_TICKETS_URL,
    );

  const conversationsRequest = () =>
    httpMock.expectOne((request) => request.method === 'GET' && request.url === CONVERSATIONS_URL);

  const driverRequests = (request: { url: string }) =>
    request.url.startsWith(`${environment.apiBaseUrl}/api/driver`);

  it('hides the shell and outlet and shows the locating gate until a position arrives', async () => {
    const token = seedToken();
    getCurrentPosition.mockImplementation((success: PositionCallback) => {
      void success;
    });
    await createArea();

    expect(root.querySelector('.location-gate')?.textContent).toContain('Finding your location…');
    expect(root.querySelector('app-portal-shell')).toBeNull();
    expect(root.querySelector('router-outlet')).toBeNull();
    httpMock.expectNone(driverRequests);

    const pendingSuccess = getCurrentPosition.mock.calls[0][0] as PositionCallback;
    pendingSuccess(position(-33, 151));
    fixture?.detectChanges();

    expect(root.querySelector('app-portal-shell')).not.toBeNull();
    const put = initialPut();
    expect(put.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    put.flush({});
  });

  it('logs out and hides tasks without calling offline DELETE when geolocation is unsupported', async () => {
    seedToken();
    Object.defineProperty(navigator, 'geolocation', {
      value: undefined,
      configurable: true,
      writable: true,
    });

    await createArea();

    expect(root.querySelector('.location-gate')?.textContent).toContain('Location access required');
    expect(root.querySelector('app-portal-shell')).toBeNull();
    expect(root.querySelector('router-outlet')).toBeNull();
    expect(getCurrentPosition).not.toHaveBeenCalled();
    expect(TestBed.inject(AuthService).token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: LOCATION_REQUIRED_TOAST }),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(TestBed.inject(PresenceSocketService).connectionState()).toBe('offline');
    expect(TestBed.inject(PresenceStore).conversations()).toEqual([]);
    expect(FakeWebSocket.instances).toHaveLength(0);
    expect(clearWatch).not.toHaveBeenCalled();
    httpMock.expectNone(driverRequests);
  });

  it('logs out and hides tasks without calling offline DELETE on initial permission denial', async () => {
    seedToken();
    failWith(PERMISSION_DENIED);

    await createArea();

    expect(getCurrentPosition).toHaveBeenCalledTimes(1);
    expect(getCurrentPosition).toHaveBeenCalledWith(
      expect.any(Function),
      expect.any(Function),
      POSITION_OPTIONS,
    );
    expect(watchPosition).not.toHaveBeenCalled();
    expect(root.querySelector('app-portal-shell')).toBeNull();
    expect(root.querySelector('router-outlet')).toBeNull();
    expect(TestBed.inject(AuthService).token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: LOCATION_REQUIRED_TOAST }),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(TestBed.inject(PresenceSocketService).connectionState()).toBe('offline');
    expect(TestBed.inject(PresenceStore).conversations()).toEqual([]);
    expect(FakeWebSocket.instances).toHaveLength(0);
    httpMock.expectNone(driverRequests);
  });

  it.each([
    ['POSITION_UNAVAILABLE', 2],
    ['TIMEOUT', 3],
  ])(
    'keeps the session, hides tasks, shows a retry gate and retries after 10s on %s',
    async (_label, code) => {
      vi.useFakeTimers();
      seedToken();
      failWith(code);
      await createArea();

      expect(root.querySelector('.location-gate')?.textContent).toContain(
        'Unable to get your location',
      );
      const retryButton = root.querySelector<HTMLButtonElement>('.location-card button');
      expect(retryButton?.textContent?.trim()).toBe('Retry location');
      expect(root.querySelector('app-portal-shell')).toBeNull();
      expect(TestBed.inject(AuthService).token()).not.toBeNull();
      expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).not.toBeNull();
      expect(navigate).not.toHaveBeenCalled();
      expect(fire).toHaveBeenCalledWith(
        expect.objectContaining({ icon: 'error', titleText: LOCATION_TRANSIENT_TOAST }),
      );
      expect(getCurrentPosition).toHaveBeenCalledTimes(1);
      httpMock.expectNone(driverRequests);

      vi.advanceTimersByTime(RETRY_DELAY_MS - 1);
      expect(getCurrentPosition).toHaveBeenCalledTimes(1);
      vi.advanceTimersByTime(1);
      expect(getCurrentPosition).toHaveBeenCalledTimes(2);
      fixture?.detectChanges();

      const manualRetry = root.querySelector<HTMLButtonElement>('.location-card button');
      expect(manualRetry?.textContent?.trim()).toBe('Retry location');
      manualRetry?.click();
      fixture?.detectChanges();
      expect(getCurrentPosition).toHaveBeenCalledTimes(3);
    },
  );

  it('immediately broadcasts rounded coordinates with auth and then broadcasts latest every 30s', async () => {
    vi.useFakeTimers();
    const token = seedToken();
    succeedWith();
    await createArea();

    expect(root.querySelector('app-portal-shell')).not.toBeNull();
    expect(root.querySelector('router-outlet')).not.toBeNull();
    expect(watchPosition).toHaveBeenCalledTimes(1);
    expect(watchPosition).toHaveBeenCalledWith(
      expect.any(Function),
      expect.any(Function),
      POSITION_OPTIONS,
    );

    const immediate = initialPut();
    expect(immediate.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    expect(immediate.request.body).toEqual({
      latitude: -33.1234568,
      longitude: 151.9876543,
    });
    immediate.flush({});

    watchSuccess?.(position(-33.876543211, 151.123456789));
    fixture?.detectChanges();
    httpMock.expectNone((request) => request.method === 'PUT');
    vi.advanceTimersByTime(BROADCAST_INTERVAL_MS - 1);
    httpMock.expectNone((request) => request.method === 'PUT');

    vi.advanceTimersByTime(1);
    const broadcast = initialPut();
    expect(broadcast.request.body).toEqual({
      latitude: -33.8765432,
      longitude: 151.1234568,
    });
    expect(broadcast.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    broadcast.flush({});

    watchSuccess?.(position(-34.5, 151.5));
    vi.advanceTimersByTime(BROADCAST_INTERVAL_MS);
    const nextBroadcast = initialPut();
    expect(nextBroadcast.request.body).toEqual({ latitude: -34.5, longitude: 151.5 });
    nextBroadcast.flush({});
  });

  it('deletes the location, logs out and clears timers when watchPosition is denied after grant', async () => {
    vi.useFakeTimers();
    const token = seedToken();
    succeedWith();
    await createArea();
    initialPut().flush({});

    watchError?.(geoError(PERMISSION_DENIED));
    fixture?.detectChanges();

    const deleteRequest = httpMock.expectOne(
      (request) => request.method === 'DELETE' && request.url === LOCATION_URL,
    );
    expect(deleteRequest.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    deleteRequest.flush(null, { status: 204, statusText: 'No Content' });

    expect(clearWatch).toHaveBeenCalledWith(77);
    expect(TestBed.inject(AuthService).token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: LOCATION_REQUIRED_TOAST }),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(root.querySelector('app-portal-shell')).toBeNull();
    expect(root.querySelector('.location-gate')?.textContent).toContain('Location access required');
    expect(TestBed.inject(PresenceSocketService).connectionState()).toBe('offline');
    expect(TestBed.inject(PresenceStore).conversations()).toEqual([]);
    expect(FakeWebSocket.instances).toHaveLength(0);

    vi.advanceTimersByTime(BROADCAST_INTERVAL_MS);
    httpMock.expectNone((request) => request.method === 'PUT');
  });

  it('swallows PUT failures without logging out or toasting', async () => {
    vi.useFakeTimers();
    seedToken();
    succeedWith();
    await createArea();

    initialPut().flush(
      { title: 'Internal Server Error', status: 500, detail: 'Storage error' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture?.detectChanges();

    expect(TestBed.inject(AuthService).token()).not.toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).not.toBeNull();
    expect(navigate).not.toHaveBeenCalled();
    expect(fire).not.toHaveBeenCalled();
    expect(root.querySelector('app-portal-shell')).not.toBeNull();
    expect(clearWatch).not.toHaveBeenCalled();
  });

  it('keeps broadcasting while navigating between driver child routes', async () => {
    vi.useFakeTimers();
    const token = seedToken();
    succeedWith();
    const testRoutes: Routes = [
      {
        path: 'driver',
        component: DriverArea,
        children: [
          { path: 'deliveries', component: TestDriverChild },
          { path: 'chat', component: TestDriverChild },
        ],
      },
    ];
    await TestBed.configureTestingModule({
      imports: [TestDriverHost],
      providers: [
        provideRouter(testRoutes),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const router = TestBed.inject(Router);
    const hostFixture = TestBed.createComponent(TestDriverHost);
    fixture = hostFixture;
    hostFixture.detectChanges();

    await router.navigateByUrl('/driver/deliveries');
    hostFixture.detectChanges();
    root = hostFixture.nativeElement as HTMLElement;

    expect(root.querySelector('app-portal-shell')).not.toBeNull();
    const deliveriesLink = root.querySelector<HTMLAnchorElement>(
      '.menu a[href="/driver/deliveries"]',
    );
    expect(deliveriesLink?.classList.contains('active')).toBe(true);
    const initial = initialPut();
    expect(initial.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    initial.flush({});

    presenceTicketRequest().flush({ ticket: 'presence-ticket-1', expiresInSeconds: 30 });
    const socket = FakeWebSocket.last();
    expect(socket.url).toBe(`${WS_BASE}/presence?ticket=presence-ticket-1`);
    socket.emitOpen();
    conversationsRequest().flush([conversation()]);
    const presenceService = TestBed.inject(PresenceSocketService);
    const presenceStore = TestBed.inject(PresenceStore);
    expect(presenceService.connectionState()).toBe('connected');

    watchSuccess?.(position(-33.5, 151.5));
    await router.navigateByUrl('/driver/chat');
    hostFixture.detectChanges();

    const chatLink = root.querySelector<HTMLAnchorElement>('.menu a[href="/driver/chat"]');
    expect(chatLink?.classList.contains('active')).toBe(true);
    expect(
      root.querySelector('.menu a[href="/driver/deliveries"]')?.classList.contains('active'),
    ).toBe(false);
    expect(getCurrentPosition).toHaveBeenCalledTimes(1);
    expect(watchPosition).toHaveBeenCalledTimes(1);
    expect(clearWatch).not.toHaveBeenCalled();
    expect(presenceService.connectionState()).toBe('connected');
    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(presenceStore.conversations()).toHaveLength(1);
    httpMock.expectNone(PRESENCE_TICKETS_URL);

    vi.advanceTimersByTime(BROADCAST_INTERVAL_MS);
    const broadcast = initialPut();
    expect(broadcast.request.body).toEqual({ latitude: -33.5, longitude: 151.5 });
    broadcast.flush({});
  });

  it('starts the presence socket and loads conversations on init', async () => {
    const token = seedToken();
    succeedWith();
    await createArea();

    const ticketRequest = presenceTicketRequest();
    expect(ticketRequest.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    ticketRequest.flush({ ticket: 'presence-ticket-1', expiresInSeconds: 30 });
    const socket = FakeWebSocket.last();
    expect(socket.url).toBe(`${WS_BASE}/presence?ticket=presence-ticket-1`);
    socket.emitOpen();

    const conversationRequest = conversationsRequest();
    expect(conversationRequest.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    conversationRequest.flush([conversation()]);
    initialPut().flush({});

    expect(TestBed.inject(PresenceSocketService).connectionState()).toBe('connected');
    expect(TestBed.inject(PresenceStore).conversations()).toHaveLength(1);
    expect(TestBed.inject(PresenceStore).conversationsLoading()).toBe(false);
  });

  it('stops presence and clears conversations and online users on destroy', async () => {
    vi.useFakeTimers();
    seedToken();
    succeedWith();
    await createArea();

    presenceTicketRequest().flush({ ticket: 'presence-ticket-1', expiresInSeconds: 30 });
    const socket = FakeWebSocket.last();
    socket.emitOpen();
    conversationsRequest().flush([conversation()]);
    initialPut().flush({});
    socket.emitMessage(JSON.stringify({ type: 'ONLINE_USERS', userIds: ['7', '9'] }));
    const socketService = TestBed.inject(PresenceSocketService);
    const store = TestBed.inject(PresenceStore);
    expect(store.onlineUserIds()).toEqual(['7', '9']);

    fixture?.destroy();
    fixture = undefined;

    expect(socket.close).toHaveBeenCalledWith(1_000);
    expect(socketService.connectionState()).toBe('offline');
    expect(store.conversations()).toEqual([]);
    expect(store.onlineUserIds()).toEqual([]);
  });

  it('stops presence and clears the store when the auth token clears', async () => {
    seedToken();
    succeedWith();
    await createArea();

    presenceTicketRequest().flush({ ticket: 'presence-ticket-1', expiresInSeconds: 30 });
    const socket = FakeWebSocket.last();
    socket.emitOpen();
    conversationsRequest().flush([conversation()]);
    initialPut().flush({});
    socket.emitMessage(JSON.stringify({ type: 'ONLINE_USERS', userIds: ['7', '9'] }));
    const socketService = TestBed.inject(PresenceSocketService);
    const store = TestBed.inject(PresenceStore);

    TestBed.inject(AuthService).logout();
    fixture?.detectChanges();
    await fixture?.whenStable();

    expect(socket.close).toHaveBeenCalledWith(1_000);
    expect(socketService.connectionState()).toBe('offline');
    expect(store.conversations()).toEqual([]);
    expect(store.onlineUserIds()).toEqual([]);
  });

  it('clears the watch and broadcast interval on destroy without deleting the location', async () => {
    vi.useFakeTimers();
    seedToken();
    succeedWith();
    await createArea();
    initialPut().flush({});

    fixture?.destroy();
    fixture = undefined;

    expect(clearWatch).toHaveBeenCalledWith(77);
    vi.advanceTimersByTime(BROADCAST_INTERVAL_MS * 2);
    httpMock.expectNone((request) => request.method === 'PUT');
    httpMock.expectNone((request) => request.method === 'DELETE');
    expect(TestBed.inject(AuthService).token()).not.toBeNull();
  });

  it('clears a pending transient retry timer on destroy', async () => {
    vi.useFakeTimers();
    seedToken();
    failWith(3);
    await createArea();
    expect(getCurrentPosition).toHaveBeenCalledTimes(1);

    fixture?.destroy();
    fixture = undefined;
    vi.advanceTimersByTime(RETRY_DELAY_MS * 2);

    expect(getCurrentPosition).toHaveBeenCalledTimes(1);
    httpMock.expectNone(driverRequests);
  });
});
