import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from '../auth/auth.models';
import { AuthService } from '../auth/auth.service';
import { authInterceptor } from '../auth/auth.interceptor';
import {
  CLOSE_NORMAL,
  CLOSE_UNAUTHORIZED,
  HEARTBEAT_INTERVAL_MS,
  RECONNECT_BASE_DELAY_MS,
} from '../chat/chat-socket.service';
import { PresenceTicketResponse } from './presence.models';
import { PresenceSocketService, buildPresenceSocketUrl } from './presence-socket.service';
import { PresenceStore } from './presence.store';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const TICKETS_URL = `${environment.apiBaseUrl}/api/presence/tickets`;
const WS_BASE = environment.apiBaseUrl.replace(/^http/, 'ws');

class FakeWebSocket {
  static instances: FakeWebSocket[] = [];

  readonly url: string;
  readyState = 0;
  closedWith: number | null = null;
  onopen: ((event: Event) => void) | null = null;
  onmessage: ((event: MessageEvent<string>) => void) | null = null;
  onerror: ((event: Event) => void) | null = null;
  onclose: ((event: CloseEvent) => void) | null = null;
  readonly send = vi.fn((_data: string): void => undefined);
  readonly close = vi.fn((code?: number, _reason?: string): void => {
    this.closedWith = code ?? null;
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

  emitMessage(raw: unknown): void {
    this.onmessage?.({ data: raw } as MessageEvent<string>);
  }

  emitClose(code: number): void {
    this.readyState = 3;
    this.onclose?.({ code, reason: '', wasClean: code === 1000 } as CloseEvent);
  }

  sentFrames(): unknown[] {
    return this.send.mock.calls.map(([raw]) => JSON.parse(raw) as unknown);
  }
}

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

function presenceTicket(value = 'presence-ticket-1'): PresenceTicketResponse {
  return { ticket: value, expiresInSeconds: 30 };
}

describe('PresenceSocketService', () => {
  let service: PresenceSocketService;
  let store: PresenceStore;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    FakeWebSocket.instances = [];
    vi.stubGlobal('WebSocket', FakeWebSocket);
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    await TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    store = TestBed.inject(PresenceStore);
    service = TestBed.inject(PresenceSocketService);
  });

  afterEach(() => {
    try {
      service.stop();
    } catch {
      // Service may already be destroyed by the test.
    }
    if (vi.isFakeTimers()) {
      vi.clearAllTimers();
      vi.useRealTimers();
    }
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  function expectTicketRequest(): TestRequest {
    return httpMock.expectOne(
      (request) => request.method === 'POST' && request.url === TICKETS_URL,
    );
  }

  function failTicket(request: TestRequest, status = 500): void {
    request.flush(
      { title: 'Server Error', status, detail: 'Server failure' },
      { status, statusText: status === 401 ? 'Unauthorized' : 'Server Error' },
    );
  }

  function openPresence(ticketValue = 'presence-ticket-1'): FakeWebSocket {
    service.start();
    const request = expectTicketRequest();
    request.flush(presenceTicket(ticketValue));
    const socket = FakeWebSocket.last();
    socket.emitOpen();
    return socket;
  }

  it('builds the presence URL from environment.apiBaseUrl and encodes the ticket', () => {
    expect(buildPresenceSocketUrl('a/b+c=')).toBe(`${WS_BASE}/presence?ticket=a%2Fb%2Bc%3D`);
  });

  it('starts idempotently, posts a ticket without a body, and opens the presence socket', () => {
    expect(service.connectionState()).toBe('offline');

    service.start();
    service.start();
    expect(service.connectionState()).toBe('connecting');

    const request = expectTicketRequest();
    expect(request.request.body).toBeNull();
    expect(request.request.headers.get('Authorization')).toBe(
      `Bearer ${localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)}`,
    );
    request.flush(presenceTicket('ticket-1'));

    expect(FakeWebSocket.instances).toHaveLength(1);
    const socket = FakeWebSocket.last();
    expect(socket.url).toBe(`${WS_BASE}/presence?ticket=ticket-1`);
    expect(service.connectionState()).toBe('connecting');

    socket.emitOpen();
    expect(service.connectionState()).toBe('connected');
    expect(service.onlineUserIds()).toEqual([]);
  });

  it('applies ONLINE_USERS and PRESENCE frames to the store and ignores malformed frames', () => {
    const debug = vi.spyOn(console, 'debug').mockImplementation(() => undefined);
    const socket = openPresence();

    socket.emitMessage(JSON.stringify({ type: 'ONLINE_USERS', userIds: ['7', '9'] }));
    expect(store.onlineUserIds()).toEqual(['7', '9']);
    expect(service.onlineUserIds()).toEqual(['7', '9']);

    socket.emitMessage(JSON.stringify({ type: 'PRESENCE', event: 'ONLINE', userId: '10' }));
    socket.emitMessage(JSON.stringify({ type: 'PRESENCE', event: 'ONLINE', userId: '10' }));
    expect(store.onlineUserIds()).toEqual(['7', '9', '10']);

    socket.emitMessage(JSON.stringify({ type: 'PRESENCE', event: 'OFFLINE', userId: '9' }));
    socket.emitMessage(JSON.stringify({ type: 'PRESENCE', event: 'OFFLINE', userId: '9' }));
    expect(store.onlineUserIds()).toEqual(['7', '10']);

    socket.emitMessage(JSON.stringify({ type: 'ONLINE_USERS', userIds: ['2'] }));
    expect(store.onlineUserIds()).toEqual(['2']);

    socket.emitMessage(JSON.stringify({ type: 'TYPING', content: 'secret content' }));
    socket.emitMessage('not-json secret content');
    socket.emitMessage(JSON.stringify({ type: 'MESSAGE', message: { id: 'x' } }));
    socket.emitMessage(42);
    socket.emitMessage(JSON.stringify({ type: 'ERROR', code: '4000', message: 'Bad secret' }));

    expect(store.onlineUserIds()).toEqual(['2']);
    expect(debug).toHaveBeenCalled();
    const logged = debug.mock.calls.flat().join(' ');
    expect(logged).not.toContain('secret');
    expect(logged).not.toContain('Bad secret');
  });

  it('sends PING every 30 seconds while connected and stops on close', () => {
    vi.useFakeTimers();
    const socket = openPresence();

    expect(socket.send).not.toHaveBeenCalled();
    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS - 1);
    expect(socket.send).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(socket.sentFrames()).toEqual([{ type: 'PING' }]);

    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS);
    expect(socket.sentFrames()).toEqual([{ type: 'PING' }, { type: 'PING' }]);

    socket.emitClose(CLOSE_NORMAL);
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS * 2);
    expect(socket.send).toHaveBeenCalledTimes(2);
  });

  it('clears online users and does not reconnect on close code 1000', () => {
    vi.useFakeTimers();
    const socket = openPresence();
    store.setOnlineUsers(['7']);

    socket.emitClose(CLOSE_NORMAL);

    expect(service.connectionState()).toBe('offline');
    expect(store.onlineUserIds()).toEqual([]);
    expect(TestBed.inject(AuthService).token()).not.toBeNull();
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('clears online users, logs out, and routes to login without reconnecting on close 4001', () => {
    vi.useFakeTimers();
    const socket = openPresence();
    store.setOnlineUsers(['7']);

    socket.emitClose(CLOSE_UNAUTHORIZED);

    expect(service.connectionState()).toBe('offline');
    expect(store.onlineUserIds()).toEqual([]);
    expect(TestBed.inject(AuthService).token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login']);
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it.each([1006, 1011])(
    'clears online users and reconnects with a fresh ticket after close %i',
    (code) => {
      vi.useFakeTimers();
      vi.spyOn(Math, 'random').mockReturnValue(0.5);
      const socket = openPresence('ticket-1');
      store.setOnlineUsers(['7']);

      socket.emitClose(code);

      expect(service.connectionState()).toBe('reconnecting');
      expect(store.onlineUserIds()).toEqual([]);
      vi.advanceTimersByTime(RECONNECT_BASE_DELAY_MS - 1);
      httpMock.expectNone(TICKETS_URL);
      vi.advanceTimersByTime(1);
      expectTicketRequest().flush(presenceTicket('ticket-2'));

      expect(FakeWebSocket.instances).toHaveLength(2);
      expect(FakeWebSocket.last().url).toBe(`${WS_BASE}/presence?ticket=ticket-2`);
    },
  );

  it('stops without retrying on HTTP 401 from the ticket endpoint', () => {
    vi.useFakeTimers();
    service.start();
    failTicket(expectTicketRequest(), 401);

    expect(service.connectionState()).toBe('offline');
    expect(TestBed.inject(AuthService).token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login']);
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('retries with a fresh ticket, resets attempts after open, and backs off on repeated failures', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    service.start();

    failTicket(expectTicketRequest());
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(RECONNECT_BASE_DELAY_MS);
    expectTicketRequest().flush(presenceTicket('ticket-2'));
    const firstSocket = FakeWebSocket.last();
    expect(firstSocket.url).toBe(`${WS_BASE}/presence?ticket=ticket-2`);
    firstSocket.emitOpen();
    expect(service.connectionState()).toBe('connected');

    firstSocket.emitClose(1006);
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(RECONNECT_BASE_DELAY_MS);
    failTicket(expectTicketRequest());
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(1_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    failTicket(expectTicketRequest());
    vi.advanceTimersByTime(3_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    failTicket(expectTicketRequest());
    vi.advanceTimersByTime(7_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    failTicket(expectTicketRequest());
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
  });

  it('retries when the ticket response is empty', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    service.start();
    expectTicketRequest().flush({ ticket: '', expiresInSeconds: 30 });

    expect(service.connectionState()).toBe('reconnecting');
    expect(FakeWebSocket.instances).toHaveLength(0);
    vi.advanceTimersByTime(RECONNECT_BASE_DELAY_MS);
    expectTicketRequest().flush(presenceTicket('ticket-2'));
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it('cancels a pending ticket request, cancels reconnect, and clears state on stop', () => {
    vi.useFakeTimers();
    service.start();
    store.setOnlineUsers(['7']);
    const request = expectTicketRequest();

    service.stop();

    expect(request.cancelled).toBe(true);
    expect(service.connectionState()).toBe('offline');
    expect(store.onlineUserIds()).toEqual([]);
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);

    service.start();
    failTicket(expectTicketRequest());
    expect(service.connectionState()).toBe('reconnecting');
    service.stop();
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
  });

  it('closes the socket with 1000 and stops timers on destroy', () => {
    vi.useFakeTimers();
    const socket = openPresence();
    store.setOnlineUsers(['7']);

    service.ngOnDestroy();

    expect(socket.close).toHaveBeenCalledWith(CLOSE_NORMAL);
    expect(service.connectionState()).toBe('offline');
    expect(store.onlineUserIds()).toEqual([]);
    socket.emitClose(1006);
    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS * 2);
    expect(socket.send).not.toHaveBeenCalled();
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
  });
});
