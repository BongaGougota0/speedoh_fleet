import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import { AuthService } from '../auth/auth.service';
import {
  ChatMessage,
  ChatTicketResponse,
  ErrorFrame,
  HistoryFrame,
  OnlineUsersFrame,
  PresenceFrame,
  ServerMessageFrame,
} from './chat.models';
import { ChatSocketService } from './chat-socket.service';
import { computeReconnectDelay } from './reconnect.util';
import { FakeWebSocket } from './testing/fake-websocket';

const TICKETS_URL = `${environment.apiBaseUrl}/api/chat/tickets`;
const WS_BASE = environment.apiBaseUrl.replace(/^http/, 'ws');

function chatMessage(overrides: Partial<ChatMessage> = {}): ChatMessage {
  return {
    id: 'm1',
    roomId: 'o42a1d3',
    senderId: '2',
    content: 'Hello',
    sentAt: '2026-12-18T14:03:22.123Z',
    ...overrides,
  };
}

function ticketResponse(overrides: Partial<ChatTicketResponse> = {}): ChatTicketResponse {
  return {
    ticket: 'ticket-1',
    roomId: 'o42a1d3',
    expiresInSeconds: 30,
    ...overrides,
  };
}

describe('ChatSocketService', () => {
  let service: ChatSocketService;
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
    service = TestBed.inject(ChatSocketService);
    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => {
    service.disconnect();
    vi.useRealTimers();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  const expectTicketRequest = (roomId = 'o42a1d3') => {
    const request = httpMock.expectOne(
      (candidate) => candidate.method === 'POST' && candidate.url === TICKETS_URL,
    );
    expect(request.request.body).toEqual({ roomId });
    return request;
  };

  const failTicketRequest = (roomId = 'o42a1d3') => {
    expectTicketRequest(roomId).flush(null, { status: 500, statusText: 'Server Error' });
  };

  const connect = (roomId = 'o42a1d3', ticket = 'ticket-1'): FakeWebSocket => {
    service.connect(roomId);
    expectTicketRequest(roomId).flush(ticketResponse({ ticket, roomId }));
    return FakeWebSocket.instances[FakeWebSocket.instances.length - 1];
  };

  it('requests a ticket for the room and opens the encoded WebSocket URL', () => {
    service.connect('dispatch_1');
    expect(service.connectionState()).toBe('connecting');

    const request = expectTicketRequest('dispatch_1');
    request.flush(ticketResponse({ ticket: 'abc+/=', roomId: 'dispatch_1' }));

    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(FakeWebSocket.instances[0].url).toBe(
      `${WS_BASE}/chat?room=${encodeURIComponent('dispatch_1')}&ticket=${encodeURIComponent('abc+/=')}`,
    );
    expect(service.connectionState()).toBe('connecting');

    FakeWebSocket.instances[0].simulateOpen();
    expect(service.connectionState()).toBe('connected');
  });

  it.each(['', 'bad room', 'room!', 'a/b', 'A'.repeat(65)])(
    'rejects invalid room %j without requesting a ticket or connecting',
    (roomId) => {
      service.connect(roomId);
      httpMock.expectNone(TICKETS_URL);
      expect(FakeWebSocket.instances).toHaveLength(0);
      expect(service.connectionState()).toBe('error');
      expect(service.roomError()).toBe('Invalid or missing room.');
    },
  );

  it('parses and emits every server frame type', () => {
    const socket = connect();
    socket.simulateOpen();

    const online: OnlineUsersFrame[] = [];
    const history: HistoryFrame[] = [];
    const messages: ServerMessageFrame[] = [];
    const presence: PresenceFrame[] = [];
    const errors: ErrorFrame[] = [];
    service.onlineUsers$.subscribe((frame) => online.push(frame));
    service.history$.subscribe((frame) => history.push(frame));
    service.messages$.subscribe((frame) => messages.push(frame));
    service.presence$.subscribe((frame) => presence.push(frame));
    service.errors$.subscribe((frame) => errors.push(frame));

    const onlineFrame: OnlineUsersFrame = { type: 'ONLINE_USERS', userIds: ['1', '2'] };
    const historyFrame: HistoryFrame = { type: 'HISTORY', messages: [chatMessage()] };
    const liveMessage = chatMessage({ id: 'm2', content: 'Live' });
    const messageFrame: ServerMessageFrame = { type: 'MESSAGE', message: liveMessage };
    const presenceFrame: PresenceFrame = { type: 'PRESENCE', event: 'ONLINE', userId: '3' };
    const errorFrame: ErrorFrame = { type: 'ERROR', code: '4003', message: 'Too long' };

    socket.simulateMessage(onlineFrame);
    socket.simulateMessage(historyFrame);
    socket.simulateMessage(messageFrame);
    socket.simulateMessage(presenceFrame);
    socket.simulateMessage(errorFrame);

    expect(online).toEqual([onlineFrame]);
    expect(history).toEqual([historyFrame]);
    expect(messages).toEqual([messageFrame]);
    expect(presence).toEqual([presenceFrame]);
    expect(errors).toEqual([errorFrame]);
    expect(debugSpy).not.toHaveBeenCalled();
  });

  it('ignores and logs unknown or malformed frames at debug level without logging content', () => {
    const socket = connect();
    socket.simulateOpen();

    const messages: ServerMessageFrame[] = [];
    const errors: ErrorFrame[] = [];
    service.messages$.subscribe((frame) => messages.push(frame));
    service.errors$.subscribe((frame) => errors.push(frame));

    socket.simulateMessage(JSON.stringify({ type: 'TYPING', userId: '2', content: 'secret text' }));
    socket.simulateMessage('{not json');
    socket.simulateMessage(JSON.stringify({ type: 'MESSAGE', message: { id: 'broken' } }));
    socket.simulateMessage(JSON.stringify({ type: 'UNKNOWN_FRAME' }));
    socket.onmessage?.({ data: 42 } as unknown as MessageEvent);

    expect(messages).toEqual([]);
    expect(errors).toEqual([]);
    expect(debugSpy).toHaveBeenCalled();

    const logged = debugSpy.mock.calls.flat().map((value: unknown) => String(value));
    expect(logged.join(' ')).toContain('TYPING');
    expect(logged.join(' ')).toContain('UNKNOWN_FRAME');
    expect(logged.join(' ')).not.toContain('secret text');
    expect(logged.join(' ')).not.toContain('Hello');
  });

  it('sends PING every 30 seconds while connected and stops on disconnect', () => {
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

    service.disconnect();
    expect(socket.closeCodes).toEqual([1000]);
    expect(service.connectionState()).toBe('offline');

    vi.advanceTimersByTime(90_000);
    expect(socket.sent).toHaveLength(2);
  });

  it('stops the heartbeat when the socket closes', () => {
    vi.useFakeTimers();
    const socket = connect();
    socket.simulateOpen();
    vi.advanceTimersByTime(30_000);
    expect(socket.sent).toHaveLength(1);

    socket.simulateClose(1000);
    vi.advanceTimersByTime(90_000);
    expect(socket.sent).toHaveLength(1);
  });

  it('reconnects after a retryable close with a fresh ticket and resets failures on open', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);

    const socket1 = connect('o42a1d3', 'ticket-1');
    socket1.simulateOpen();
    socket1.simulateClose(1011);
    expect(service.connectionState()).toBe('reconnecting');

    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    expectTicketRequest('o42a1d3').flush(ticketResponse({ ticket: 'ticket-2' }));
    expect(FakeWebSocket.instances).toHaveLength(2);
    expect(FakeWebSocket.instances[1].url).toContain('ticket=ticket-2');
    expect(service.connectionState()).toBe('reconnecting');

    FakeWebSocket.instances[1].simulateOpen();
    expect(service.connectionState()).toBe('connected');

    FakeWebSocket.instances[1].simulateClose(1011);
    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    expectTicketRequest('o42a1d3').flush(ticketResponse({ ticket: 'ticket-3' }));
    expect(FakeWebSocket.instances).toHaveLength(3);
  });

  it('retries failed ticket requests with exponential backoff and gives up after five failed attempts', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);

    service.connect('o42a1d3');

    failTicketRequest('o42a1d3'); // attempt 1 fails, retry after 1 s
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    failTicketRequest('o42a1d3'); // attempt 2 fails, retry after 2 s
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(1_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    failTicketRequest('o42a1d3'); // attempt 3 fails, retry after 4 s
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(3_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    failTicketRequest('o42a1d3'); // attempt 4 fails, retry after 8 s
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(7_999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);

    failTicketRequest('o42a1d3'); // attempt 5 fails, no more retries
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(120_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('computes exponential backoff starting at 1 s, capped at 30 s, with ±20 % jitter', () => {
    expect(computeReconnectDelay(1, () => 0.5)).toBe(1_000);
    expect(computeReconnectDelay(2, () => 0.5)).toBe(2_000);
    expect(computeReconnectDelay(3, () => 0.5)).toBe(4_000);
    expect(computeReconnectDelay(4, () => 0.5)).toBe(8_000);
    expect(computeReconnectDelay(5, () => 0.5)).toBe(16_000);
    expect(computeReconnectDelay(6, () => 0.5)).toBe(30_000);
    expect(computeReconnectDelay(10, () => 0.5)).toBe(30_000);
    expect(computeReconnectDelay(1, () => 0)).toBe(800);
    expect(computeReconnectDelay(1, () => 1)).toBe(1_200);
    expect(computeReconnectDelay(6, () => 0)).toBe(24_000);
    expect(computeReconnectDelay(6, () => 1)).toBe(30_000);
  });

  it('treats close 4003 as an error and reconnects with backoff', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    const errors: ErrorFrame[] = [];
    service.errors$.subscribe((frame) => errors.push(frame));

    const socket = connect();
    socket.simulateOpen();
    socket.simulateClose(4003);

    expect(errors).toEqual([
      { type: 'ERROR', code: '4003', message: 'Message exceeds 2000 characters' },
    ]);
    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(1_000);
    expectTicketRequest('o42a1d3').flush(ticketResponse({ ticket: 'ticket-2' }));
    expect(FakeWebSocket.instances).toHaveLength(2);
  });

  it('does not reconnect on close 1000', () => {
    vi.useFakeTimers();
    const socket = connect();
    socket.simulateOpen();
    socket.simulateClose(1000);

    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it('logs out and routes to /login on close 4001 without reconnecting', () => {
    vi.useFakeTimers();
    const logoutSpy = vi.spyOn(auth, 'logout');
    const socket = connect();
    socket.simulateOpen();
    socket.simulateClose(4001);

    expect(logoutSpy).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it('shows the room error on close 4002 without reconnecting', () => {
    vi.useFakeTimers();
    const socket = connect();
    socket.simulateOpen();
    socket.simulateClose(4002);

    expect(service.connectionState()).toBe('error');
    expect(service.roomError()).toBe('Invalid or missing room.');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it.each([403, 404])(
    'sets the room unavailable error on ticket %i without reconnecting',
    (status) => {
      vi.useFakeTimers();
      service.connect('o42a1d3');
      expectTicketRequest('o42a1d3').flush(
        { title: status === 403 ? 'Forbidden' : 'Not Found', status },
        { status, statusText: status === 403 ? 'Forbidden' : 'Not Found' },
      );

      expect(service.connectionState()).toBe('error');
      expect(service.roomError()).toBe('Chat room is no longer available');
      vi.advanceTimersByTime(60_000);
      httpMock.expectNone(TICKETS_URL);
      expect(FakeWebSocket.instances).toHaveLength(0);
    },
  );

  it('emits ERROR 4004 frames and keeps the socket open', () => {
    const socket = connect();
    socket.simulateOpen();
    const errors: ErrorFrame[] = [];
    service.errors$.subscribe((frame) => errors.push(frame));

    socket.simulateMessage({
      type: 'ERROR',
      code: '4004',
      message: 'Chat room is no longer available',
    });

    expect(errors).toEqual([
      { type: 'ERROR', code: '4004', message: 'Chat room is no longer available' },
    ]);
    expect(service.connectionState()).toBe('connected');
    expect(socket.closeCodes).toEqual([]);
  });

  it('stops reconnecting when the ticket endpoint returns 401', () => {
    vi.useFakeTimers();
    service.connect('o42a1d3');
    expectTicketRequest('o42a1d3').flush(null, {
      status: 401,
      statusText: 'Unauthorized',
    });

    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('sends MESSAGE frames only while connected and reports send failures', () => {
    const socket = connect();
    expect(service.sendMessage('before open')).toBe(false);

    socket.simulateOpen();
    expect(service.sendMessage('hello')).toBe(true);
    expect(socket.sent).toEqual([JSON.stringify({ type: 'MESSAGE', content: 'hello' })]);

    const sendSpy = vi.spyOn(socket, 'send').mockImplementation(() => {
      throw new Error('socket failed');
    });
    expect(service.sendMessage('fails')).toBe(false);
    sendSpy.mockRestore();

    socket.simulateClose(1000);
    expect(service.sendMessage('offline')).toBe(false);
  });

  it('cancels a pending ticket request on disconnect', () => {
    service.connect('o42a1d3');
    const request = expectTicketRequest('o42a1d3');
    service.disconnect();

    expect(request.cancelled).toBe(true);
    expect(FakeWebSocket.instances).toHaveLength(0);
    expect(service.connectionState()).toBe('offline');
  });

  it('closes a connecting socket with 1000 and ignores late events on disconnect', () => {
    const socket = connect();
    service.disconnect();

    expect(socket.closeCodes).toEqual([1000]);
    const messages: ServerMessageFrame[] = [];
    service.messages$.subscribe((frame) => messages.push(frame));
    socket.onopen?.({ type: 'open' } as unknown as Event);
    socket.onmessage?.({
      data: JSON.stringify({ type: 'MESSAGE', message: chatMessage() }),
    } as unknown as MessageEvent);

    expect(service.connectionState()).toBe('offline');
    expect(messages).toEqual([]);
  });

  it('clears a pending reconnect timer on disconnect', () => {
    vi.useFakeTimers();
    service.connect('o42a1d3');
    failTicketRequest('o42a1d3');
    expect(service.connectionState()).toBe('reconnecting');

    service.disconnect();
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('closes the socket and clears timers when the service is destroyed', () => {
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

  describe('send failed frame logging', () => {
    it('logs only the frame type, never the message content', () => {
      const socket = connect();
      socket.simulateOpen();
      const sendSpy = vi.spyOn(socket, 'send').mockImplementation(() => {
        throw new Error('socket failed');
      });

      expect(service.sendMessage('private content')).toBe(false);
      sendSpy.mockRestore();

      const logged = debugSpy.mock.calls.flat().map((value: unknown) => String(value));
      expect(logged.join(' ')).toContain('MESSAGE');
      expect(logged.join(' ')).not.toContain('private content');
    });
  });
});
