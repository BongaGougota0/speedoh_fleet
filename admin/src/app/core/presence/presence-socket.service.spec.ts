import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import { AuthService } from '../auth/auth.service';
import { FakeWebSocket } from '../chat/testing/fake-websocket';
import { PresenceTicketResponse } from './presence.models';
import { PresenceSocketService } from './presence-socket.service';

const TICKETS_URL = `${environment.apiBaseUrl}/api/presence/tickets`;
const WS_BASE = environment.apiBaseUrl.replace(/^http/, 'ws');

function ticket(ticketValue = 'presence-ticket-1'): PresenceTicketResponse {
  return { ticket: ticketValue, expiresInSeconds: 30 };
}

describe('PresenceSocketService', () => {
  let service: PresenceSocketService;
  let httpMock: HttpTestingController;
  let auth: AuthService;
  let navigate: ReturnType<typeof vi.spyOn>;
  let debugSpy: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    vi.clearAllMocks();
    FakeWebSocket.reset();
    vi.stubGlobal('WebSocket', FakeWebSocket);
    debugSpy = vi.spyOn(console, 'debug').mockImplementation(() => {});
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(PresenceSocketService);
    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => {
    service.stop();
    vi.useRealTimers();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  const expectTicketRequest = () => {
    const request = httpMock.expectOne(
      (candidate) => candidate.method === 'POST' && candidate.url === TICKETS_URL,
    );
    expect(request.request.body).toBeNull();
    return request;
  };

  const connect = (ticketValue = 'presence-ticket-1'): FakeWebSocket => {
    service.start();
    expectTicketRequest().flush(ticket(ticketValue));
    return FakeWebSocket.instances[FakeWebSocket.instances.length - 1];
  };

  it('posts for a ticket and opens the encoded /presence WebSocket URL', () => {
    service.start();
    expect(service.connectionState()).toBe('connecting');

    expectTicketRequest().flush(ticket('abc+/='));

    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(FakeWebSocket.instances[0].url).toBe(
      `${WS_BASE}/presence?ticket=${encodeURIComponent('abc+/=')}`,
    );
    expect(service.connectionState()).toBe('connecting');

    FakeWebSocket.instances[0].simulateOpen();
    expect(service.connectionState()).toBe('connected');
  });

  it('start is idempotent while running', () => {
    const socket = connect();
    socket.simulateOpen();

    service.start();

    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it('replaces the online set on ONLINE_USERS and applies PRESENCE add/remove', () => {
    const socket = connect();
    socket.simulateOpen();

    socket.simulateMessage({ type: 'ONLINE_USERS', userIds: ['1', '2'] });
    expect(Array.from(service.onlineUserIds())).toEqual(['1', '2']);

    socket.simulateMessage({ type: 'ONLINE_USERS', userIds: ['3'] });
    expect(Array.from(service.onlineUserIds())).toEqual(['3']);

    socket.simulateMessage({ type: 'PRESENCE', event: 'ONLINE', userId: '4' });
    socket.simulateMessage({ type: 'PRESENCE', event: 'ONLINE', userId: '4' });
    expect(Array.from(service.onlineUserIds()).sort()).toEqual(['3', '4']);

    socket.simulateMessage({ type: 'PRESENCE', event: 'OFFLINE', userId: '3' });
    expect(Array.from(service.onlineUserIds())).toEqual(['4']);

    socket.simulateMessage({ type: 'PRESENCE', event: 'OFFLINE', userId: '99' });
    expect(Array.from(service.onlineUserIds())).toEqual(['4']);
  });

  it('ignores malformed, unknown and non-text frames at debug without logging content', () => {
    const socket = connect();
    socket.simulateOpen();

    socket.simulateMessage('{not json');
    socket.simulateMessage(JSON.stringify({ type: 'TYPING', content: 'secret text' }));
    socket.simulateMessage(JSON.stringify({ type: 'PRESENCE', event: 'AWAY', userId: '1' }));
    socket.simulateMessage(JSON.stringify({ type: 'UNKNOWN_FRAME' }));
    socket.onmessage?.({ data: 42 } as unknown as MessageEvent);

    expect(service.onlineUserIds().size).toBe(0);
    expect(debugSpy).toHaveBeenCalled();
    const logged = debugSpy.mock.calls.flat().map((value: unknown) => String(value));
    expect(logged.join(' ')).toContain('TYPING');
    expect(logged.join(' ')).not.toContain('secret text');
  });

  it('logs ERROR frame codes at debug without closing the socket', () => {
    const socket = connect();
    socket.simulateOpen();

    socket.simulateMessage({ type: 'ERROR', code: '4000', message: 'Invalid message' });

    expect(service.connectionState()).toBe('connected');
    const logged = debugSpy.mock.calls.flat().map((value: unknown) => String(value));
    expect(logged.join(' ')).toContain('4000');
  });

  it('sends PING every 30 seconds while connected and stops on stop', () => {
    vi.useFakeTimers();
    const socket = connect();
    socket.simulateOpen();
    expect(service.connectionState()).toBe('connected');

    vi.advanceTimersByTime(29_999);
    expect(socket.sent).toEqual([]);
    vi.advanceTimersByTime(1);
    expect(socket.sent).toEqual([JSON.stringify({ type: 'PING' })]);
    vi.advanceTimersByTime(30_000);
    expect(socket.sent).toHaveLength(2);

    service.stop();
    expect(socket.closeCodes).toEqual([1000]);
    expect(service.connectionState()).toBe('offline');
    expect(service.onlineUserIds().size).toBe(0);

    vi.advanceTimersByTime(90_000);
    expect(socket.sent).toHaveLength(2);
  });

  it('clears the online set on close and reconnects with a fresh ticket after backoff', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);

    const socket1 = connect('ticket-1');
    socket1.simulateOpen();
    socket1.simulateMessage({ type: 'ONLINE_USERS', userIds: ['1'] });
    expect(service.onlineUserIds().size).toBe(1);

    socket1.simulateClose(1011);
    expect(service.onlineUserIds().size).toBe(0);
    expect(service.connectionState()).toBe('reconnecting');

    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    expectTicketRequest().flush(ticket('ticket-2'));
    expect(FakeWebSocket.instances).toHaveLength(2);
    expect(FakeWebSocket.instances[1].url).toContain('ticket=ticket-2');
    expect(service.connectionState()).toBe('reconnecting');

    FakeWebSocket.instances[1].simulateOpen();
    expect(service.connectionState()).toBe('connected');
  });

  it('retries failed ticket requests with exponential backoff and gives up after five attempts', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);

    service.start();

    expectTicketRequest().flush(null, { status: 500, statusText: 'Server Error' });
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    expectTicketRequest().flush(null, { status: 500, statusText: 'Server Error' });
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(1_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    expectTicketRequest().flush(null, { status: 500, statusText: 'Server Error' });
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(3_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    expectTicketRequest().flush(null, { status: 500, statusText: 'Server Error' });
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(7_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    expectTicketRequest().flush(null, { status: 500, statusText: 'Server Error' });
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(120_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('stops without reconnecting on close 1000 and logs out on close 4001', () => {
    vi.useFakeTimers();
    const socket = connect();
    socket.simulateOpen();
    socket.simulateClose(1000);
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);

    const logoutSpy = vi.spyOn(auth, 'logout');
    const second = connect('ticket-2');
    second.simulateOpen();
    second.simulateClose(4001);

    expect(logoutSpy).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(service.connectionState()).toBe('offline');
    expect(service.onlineUserIds().size).toBe(0);
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
  });

  it('stops retrying when the ticket endpoint returns 401', () => {
    vi.useFakeTimers();
    service.start();
    expectTicketRequest().flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('cancels a pending ticket request and closes the socket on stop', () => {
    service.start();
    const pending = expectTicketRequest();
    service.stop();

    expect(pending.cancelled).toBe(true);
    expect(FakeWebSocket.instances).toHaveLength(0);
    expect(service.connectionState()).toBe('offline');

    const socket = connect();
    service.stop();
    expect(socket.closeCodes).toEqual([1000]);
  });

  it('tears down timers and sockets when the service is destroyed', () => {
    vi.useFakeTimers();
    const socket = connect();
    socket.simulateOpen();
    vi.advanceTimersByTime(30_000);
    expect(socket.sent).toHaveLength(1);

    TestBed.resetTestingModule();

    expect(socket.closeCodes).toEqual([1000]);
    vi.advanceTimersByTime(90_000);
    expect(socket.sent).toHaveLength(1);
  });
});
