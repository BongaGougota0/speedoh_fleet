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
  CLOSE_INVALID_ROOM,
  CLOSE_MESSAGE_TOO_LONG,
  CLOSE_NORMAL,
  CLOSE_UNAUTHORIZED,
  ChatSocketService,
  HEARTBEAT_INTERVAL_MS,
  RECONNECT_BASE_DELAY_MS,
  RECONNECT_MAX_DELAY_MS,
  buildChatSocketUrl,
  computeReconnectDelay,
} from './chat-socket.service';
import {
  CHAT_CONTENT_TOO_LONG_MESSAGE,
  ChatMessage,
  ServerFrame,
  TicketResponse,
} from './chat.models';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const TICKETS_URL = `${environment.apiBaseUrl}/api/chat/tickets`;
const WS_BASE = environment.apiBaseUrl.replace(/^http/, 'ws');
const ROOM_ID = 'o42a1d3';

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

function ticket(roomId = ROOM_ID, value = 'ticket-1'): TicketResponse {
  return { ticket: value, roomId, expiresInSeconds: 30 };
}

function expectTicketRequest(httpMock: HttpTestingController): TestRequest {
  return httpMock.expectOne((request) => request.method === 'POST' && request.url === TICKETS_URL);
}

function failTicket(request: TestRequest, status = 500): void {
  request.flush(
    { title: 'Internal Server Error', status, detail: 'Server failure' },
    { status, statusText: status === 401 ? 'Unauthorized' : 'Internal Server Error' },
  );
}

describe('ChatSocketService', () => {
  let service: ChatSocketService;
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
    service = TestBed.inject(ChatSocketService);
  });

  afterEach(() => {
    try {
      service.disconnect();
    } catch {
      // Service may already be destroyed by a test.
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

  it('builds the contract WebSocket URL from environment.apiBaseUrl with encoded params', () => {
    expect(buildChatSocketUrl(ROOM_ID, 'ticket-1')).toBe(
      `${WS_BASE}/chat?room=${ROOM_ID}&ticket=ticket-1`,
    );
    expect(buildChatSocketUrl('dispatch_1', 'a/b+c=')).toBe(
      `${WS_BASE}/chat?room=dispatch_1&ticket=a%2Fb%2Bc%3D`,
    );
  });

  it('fetches a ticket with auth and opens the WebSocket for the room', () => {
    expect(service.connectionState()).toBe('offline');

    service.connect(ROOM_ID);
    expect(service.connectionState()).toBe('connecting');

    const request = expectTicketRequest(httpMock);
    expect(request.request.body).toEqual({ roomId: ROOM_ID });
    expect(request.request.headers.get('Authorization')).toBe(
      `Bearer ${localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)}`,
    );
    request.flush(ticket(ROOM_ID, 'ticket-1'));

    expect(FakeWebSocket.instances).toHaveLength(1);
    const socket = FakeWebSocket.last();
    expect(socket.url).toBe(`${WS_BASE}/chat?room=${ROOM_ID}&ticket=ticket-1`);
    expect(service.connectionState()).toBe('connecting');

    socket.emitOpen();
    expect(service.connectionState()).toBe('connected');
  });

  it.each(['', 'bad room', 'a'.repeat(65), 'room?x=1'])(
    'rejects invalid room %j before requesting a ticket or creating a socket',
    (roomId) => {
      service.connect(roomId);

      expect(service.connectionState()).toBe('error');
      httpMock.expectNone(TICKETS_URL);
      expect(FakeWebSocket.instances).toHaveLength(0);
    },
  );

  it('accepts a 64-character room id', () => {
    const roomId = 'a'.repeat(64);
    service.connect(roomId);

    expect(service.connectionState()).toBe('connecting');
    expectTicketRequest(httpMock).flush(ticket(roomId, 'ticket-64'));
    expect(FakeWebSocket.last().url).toContain(`room=${roomId}`);
  });

  it('parses every server frame type and emits typed frames in order', () => {
    const received: ServerFrame[] = [];
    const subscription = service.frames$.subscribe((frame) => received.push(frame));
    service.connect(ROOM_ID);
    expectTicketRequest(httpMock).flush(ticket());
    const socket = FakeWebSocket.last();
    socket.emitOpen();

    const historyMessage: ChatMessage = {
      id: 'm1',
      roomId: ROOM_ID,
      senderId: '9',
      content: 'First reply',
      sentAt: '2026-12-18T10:00:00.000Z',
    };
    const liveMessage: ChatMessage = {
      id: 'm2',
      roomId: ROOM_ID,
      senderId: '7',
      content: 'Live reply',
      sentAt: '2026-12-18T10:01:00.000Z',
    };

    socket.emitMessage(JSON.stringify({ type: 'ONLINE_USERS', userIds: ['7', '9'] }));
    socket.emitMessage(JSON.stringify({ type: 'HISTORY', messages: [historyMessage] }));
    socket.emitMessage(JSON.stringify({ type: 'MESSAGE', message: liveMessage }));
    socket.emitMessage(JSON.stringify({ type: 'PRESENCE', event: 'ONLINE', userId: '10' }));
    socket.emitMessage(JSON.stringify({ type: 'PRESENCE', event: 'OFFLINE', userId: '9' }));
    socket.emitMessage(JSON.stringify({ type: 'ERROR', code: '4000', message: 'Invalid message' }));

    expect(received).toEqual([
      { type: 'ONLINE_USERS', userIds: ['7', '9'] },
      { type: 'HISTORY', messages: [historyMessage] },
      { type: 'MESSAGE', message: liveMessage },
      { type: 'PRESENCE', event: 'ONLINE', userId: '10' },
      { type: 'PRESENCE', event: 'OFFLINE', userId: '9' },
      { type: 'ERROR', code: '4000', message: 'Invalid message' },
    ]);
    subscription.unsubscribe();
  });

  it('ignores unknown and malformed frames and logs only at debug without content', () => {
    const debug = vi.spyOn(console, 'debug').mockImplementation(() => undefined);
    const received: ServerFrame[] = [];
    const subscription = service.frames$.subscribe((frame) => received.push(frame));
    service.connect(ROOM_ID);
    expectTicketRequest(httpMock).flush(ticket());
    const socket = FakeWebSocket.last();
    socket.emitOpen();

    socket.emitMessage(JSON.stringify({ type: 'TYPING', content: 'secret content' }));
    socket.emitMessage('not-json');
    socket.emitMessage(JSON.stringify({ type: 'MESSAGE', message: { id: 'broken' } }));
    socket.emitMessage(42);
    socket.emitMessage(JSON.stringify({ type: 'ERROR', code: '4000', message: 'Bad input' }));

    expect(received).toEqual([{ type: 'ERROR', code: '4000', message: 'Bad input' }]);
    expect(debug).toHaveBeenCalledTimes(4);
    const logged = debug.mock.calls.flat().join(' ');
    expect(logged).not.toContain('secret content');
    subscription.unsubscribe();
  });

  it('emits ERROR 4004 room-unavailable frames and keeps the socket open', () => {
    const received: ServerFrame[] = [];
    const subscription = service.frames$.subscribe((frame) => received.push(frame));
    service.connect(ROOM_ID);
    expectTicketRequest(httpMock).flush(ticket());
    const socket = FakeWebSocket.last();
    socket.emitOpen();

    socket.emitMessage(
      JSON.stringify({
        type: 'ERROR',
        code: '4004',
        message: 'Chat room is no longer available',
      }),
    );

    expect(received).toEqual([
      { type: 'ERROR', code: '4004', message: 'Chat room is no longer available' },
    ]);
    expect(service.connectionState()).toBe('connected');
    expect(socket.close).not.toHaveBeenCalled();
    subscription.unsubscribe();
  });

  it('sends client MESSAGE frames only while open and rejects invalid content', () => {
    service.connect(ROOM_ID);
    expectTicketRequest(httpMock).flush(ticket());
    const socket = FakeWebSocket.last();

    expect(service.sendMessage('Before open')).toBe(false);
    expect(socket.send).not.toHaveBeenCalled();

    socket.emitOpen();
    expect(service.sendMessage('  Hello team  ')).toBe(true);
    expect(socket.sentFrames()).toEqual([{ type: 'MESSAGE', content: '  Hello team  ' }]);

    expect(service.sendMessage('   ')).toBe(false);
    expect(service.sendMessage('a'.repeat(2001))).toBe(false);
    expect(socket.send).toHaveBeenCalledTimes(1);
  });

  it('sends PING every 30 seconds while connected and stops on close', () => {
    vi.useFakeTimers();
    service.connect(ROOM_ID);
    expectTicketRequest(httpMock).flush(ticket());
    const socket = FakeWebSocket.last();
    socket.emitOpen();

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

  it('computes exponential backoff with ±20% jitter capped at 30 seconds', () => {
    expect(computeReconnectDelay(1, () => 0.5)).toBe(RECONNECT_BASE_DELAY_MS);
    expect(computeReconnectDelay(1, () => 0)).toBe(800);
    expect(computeReconnectDelay(1, () => 1)).toBe(1_200);
    expect(computeReconnectDelay(2, () => 0.5)).toBe(2_000);
    expect(computeReconnectDelay(3, () => 0.5)).toBe(4_000);
    expect(computeReconnectDelay(4, () => 0.5)).toBe(8_000);
    expect(computeReconnectDelay(5, () => 0.5)).toBe(16_000);
    expect(computeReconnectDelay(20, () => 0.5)).toBe(RECONNECT_MAX_DELAY_MS);
    expect(computeReconnectDelay(20, () => 1)).toBe(RECONNECT_MAX_DELAY_MS);
    expect(computeReconnectDelay(20, () => 0)).toBe(24_000);
  });

  it('backs off exponentially on repeated failures and goes offline after 5 attempts', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    service.connect(ROOM_ID);
    expect(service.connectionState()).toBe('connecting');

    failTicket(expectTicketRequest(httpMock));
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    failTicket(expectTicketRequest(httpMock));
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(1_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    failTicket(expectTicketRequest(httpMock));
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(3_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    failTicket(expectTicketRequest(httpMock));
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(7_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    failTicket(expectTicketRequest(httpMock));
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('requests a fresh ticket on retry and resets attempts after a successful open', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    service.connect(ROOM_ID);

    failTicket(expectTicketRequest(httpMock));
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(RECONNECT_BASE_DELAY_MS);

    expectTicketRequest(httpMock).flush(ticket(ROOM_ID, 'ticket-2'));
    const firstSocket = FakeWebSocket.last();
    expect(firstSocket.url).toContain('ticket=ticket-2');
    firstSocket.emitOpen();
    expect(service.connectionState()).toBe('connected');

    firstSocket.emitClose(1006);
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(RECONNECT_BASE_DELAY_MS - 1);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    expectTicketRequest(httpMock).flush(ticket(ROOM_ID, 'ticket-3'));

    expect(FakeWebSocket.instances).toHaveLength(2);
    expect(FakeWebSocket.last().url).toContain('ticket=ticket-3');
  });

  it('stops reconnecting on HTTP 401 from the ticket endpoint', () => {
    vi.useFakeTimers();
    service.connect(ROOM_ID);
    failTicket(expectTicketRequest(httpMock), 401);

    expect(service.connectionState()).toBe('offline');
    expect(TestBed.inject(AuthService).token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login']);
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it.each([403, 404])(
    'shows the room error and does not reconnect on HTTP %i from the ticket endpoint',
    (status) => {
      vi.useFakeTimers();
      service.connect(ROOM_ID);
      expectTicketRequest(httpMock).flush(
        { title: status === 403 ? 'Forbidden' : 'Not Found', status, detail: 'Access denied' },
        { status, statusText: status === 403 ? 'Forbidden' : 'Not Found' },
      );

      expect(service.connectionState()).toBe('error');
      expect(TestBed.inject(AuthService).token()).not.toBeNull();
      expect(navigate).not.toHaveBeenCalled();
      vi.advanceTimersByTime(60_000);
      httpMock.expectNone(TICKETS_URL);
      expect(FakeWebSocket.instances).toHaveLength(0);
    },
  );

  it('does not reconnect on close code 1000', () => {
    vi.useFakeTimers();
    service.connect(ROOM_ID);
    expectTicketRequest(httpMock).flush(ticket());
    const socket = FakeWebSocket.last();
    socket.emitOpen();

    socket.emitClose(CLOSE_NORMAL);

    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('logs out and routes to login without reconnecting on close code 4001', () => {
    vi.useFakeTimers();
    service.connect(ROOM_ID);
    expectTicketRequest(httpMock).flush(ticket());
    const socket = FakeWebSocket.last();
    socket.emitOpen();
    expect(TestBed.inject(AuthService).token()).not.toBeNull();

    socket.emitClose(CLOSE_UNAUTHORIZED);

    expect(TestBed.inject(AuthService).token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it('shows the room error and does not reconnect on close code 4002', () => {
    vi.useFakeTimers();
    service.connect(ROOM_ID);
    expectTicketRequest(httpMock).flush(ticket());
    const socket = FakeWebSocket.last();
    socket.emitOpen();

    socket.emitClose(CLOSE_INVALID_ROOM);

    expect(service.connectionState()).toBe('error');
    expect(navigate).not.toHaveBeenCalled();
    expect(TestBed.inject(AuthService).token()).not.toBeNull();
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it('emits an ERROR and reconnects with backoff on close code 4003', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    const received: ServerFrame[] = [];
    const subscription = service.frames$.subscribe((frame) => received.push(frame));
    service.connect(ROOM_ID);
    expectTicketRequest(httpMock).flush(ticket());
    const socket = FakeWebSocket.last();
    socket.emitOpen();

    socket.emitClose(CLOSE_MESSAGE_TOO_LONG);

    expect(received).toEqual([
      { type: 'ERROR', code: '4003', message: CHAT_CONTENT_TOO_LONG_MESSAGE },
    ]);
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(RECONNECT_BASE_DELAY_MS);
    expectTicketRequest(httpMock).flush(ticket(ROOM_ID, 'ticket-2'));
    expect(FakeWebSocket.instances).toHaveLength(2);
    subscription.unsubscribe();
  });

  it('closes the socket with 1000, clears timers, and ignores late events on destroy', () => {
    vi.useFakeTimers();
    const completed = vi.fn();
    service.frames$.subscribe({ complete: completed });
    service.connect(ROOM_ID);
    expectTicketRequest(httpMock).flush(ticket());
    const socket = FakeWebSocket.last();
    socket.emitOpen();

    service.ngOnDestroy();

    expect(socket.close).toHaveBeenCalledWith(CLOSE_NORMAL);
    expect(service.connectionState()).toBe('offline');
    expect(completed).toHaveBeenCalledTimes(1);
    socket.emitClose(1006);
    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS * 2);
    expect(socket.send).not.toHaveBeenCalled();
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
  });

  it('cancels a pending ticket request and reconnect timer on disconnect', () => {
    vi.useFakeTimers();
    service.connect(ROOM_ID);
    const request = expectTicketRequest(httpMock);
    service.disconnect();
    expect(service.connectionState()).toBe('offline');
    expect(request.cancelled).toBe(true);
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);

    service.connect(ROOM_ID);
    failTicket(expectTicketRequest(httpMock));
    expect(service.connectionState()).toBe('reconnecting');
    service.disconnect();
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });
});
