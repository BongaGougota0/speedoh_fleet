import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import { AuthService } from '../auth/auth.service';
import { FakeWebSocket } from '../chat/testing/fake-websocket';
import {
  FLEET_FORBIDDEN_MESSAGE,
  FleetErrorFrame,
  FleetLocation,
  FleetTicketResponse,
  FleetViewport,
  LocationFrame,
  RemovedFrame,
  SnapshotFrame,
} from './fleet.models';
import { FleetSocketService } from './fleet-socket.service';

const TICKETS_URL = `${environment.apiBaseUrl}/api/fleet/tickets`;
const WS_BASE = environment.apiBaseUrl.replace(/^http/, 'ws');
const JOHANNESBURG_VIEWPORT: FleetViewport = {
  latitude: -26.2041,
  longitude: 28.0473,
  radiusKm: 15,
};

function ticketResponse(ticket = 'fleet-ticket-1'): FleetTicketResponse {
  return { ticket, expiresInSeconds: 30 };
}

function location(overrides: Partial<FleetLocation> = {}): FleetLocation {
  return {
    driverId: 2,
    driverName: 'Sipho Driver',
    latitude: -26.2,
    longitude: 28.04,
    updatedAt: '2026-12-19T12:00:00.000Z',
    ...overrides,
  };
}

describe('FleetSocketService', () => {
  let service: FleetSocketService;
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
    service = TestBed.inject(FleetSocketService);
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

  const expectTicketRequest = () => {
    const request = httpMock.expectOne(
      (candidate) => candidate.method === 'POST' && candidate.url === TICKETS_URL,
    );
    expect(request.request.body).toBeNull();
    return request;
  };

  const connect = (
    viewport: FleetViewport = JOHANNESBURG_VIEWPORT,
    ticket = 'fleet-ticket-1',
  ): FakeWebSocket => {
    service.connect(viewport);
    expectTicketRequest().flush(ticketResponse(ticket));
    return FakeWebSocket.instances[FakeWebSocket.instances.length - 1];
  };

  const sentFrames = (socket: FakeWebSocket): unknown[] =>
    socket.sent.map((raw) => JSON.parse(raw) as unknown);

  it('posts for a ticket with a null body and opens the encoded /fleet WebSocket URL', () => {
    service.connect(JOHANNESBURG_VIEWPORT);
    expect(service.connectionState()).toBe('connecting');

    expectTicketRequest().flush(ticketResponse('abc+/='));

    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(FakeWebSocket.instances[0].url).toBe(
      `${WS_BASE}/fleet?ticket=${encodeURIComponent('abc+/=')}`,
    );
    expect(service.connectionState()).toBe('connecting');

    FakeWebSocket.instances[0].simulateOpen();
    expect(service.connectionState()).toBe('connected');
  });

  it.each([
    { ticket: '', expiresInSeconds: 30 },
    { ticket: 42, expiresInSeconds: 30 },
  ])('retries after a malformed ticket response %j', (response) => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);

    service.connect(JOHANNESBURG_VIEWPORT);
    expectTicketRequest().flush(response as unknown as FleetTicketResponse);

    expect(service.connectionState()).toBe('reconnecting');
    expect(FakeWebSocket.instances).toHaveLength(0);

    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    expectTicketRequest().flush(ticketResponse('fleet-ticket-2'));

    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(FakeWebSocket.instances[0].url).toContain('ticket=fleet-ticket-2');
  });

  it('sends the initial VIEWPORT on open and sends PING every 30 seconds while connected', () => {
    vi.useFakeTimers();
    const socket = connect();
    socket.simulateOpen();
    expect(service.connectionState()).toBe('connected');

    expect(sentFrames(socket)).toEqual([
      { type: 'VIEWPORT', latitude: -26.2041, longitude: 28.0473, radiusKm: 15 },
    ]);

    vi.advanceTimersByTime(29_999);
    expect(socket.sent).toHaveLength(1);
    vi.advanceTimersByTime(1);
    expect(sentFrames(socket)[1]).toEqual({ type: 'PING' });
    vi.advanceTimersByTime(30_000);
    expect(socket.sent).toHaveLength(3);

    service.disconnect();
    expect(socket.closeCodes).toEqual([1000]);
    expect(service.connectionState()).toBe('offline');

    vi.advanceTimersByTime(90_000);
    expect(socket.sent).toHaveLength(3);
  });

  it('stops the heartbeat when the socket closes', () => {
    vi.useFakeTimers();
    const socket = connect();
    socket.simulateOpen();
    vi.advanceTimersByTime(30_000);
    expect(socket.sent).toHaveLength(2);

    socket.simulateClose(1000);
    vi.advanceTimersByTime(90_000);
    expect(socket.sent).toHaveLength(2);
  });

  it('sends VIEWPORT immediately on setViewport while connected', () => {
    const socket = connect();
    socket.simulateOpen();
    socket.sent.length = 0;

    const moved: FleetViewport = { latitude: -26.5, longitude: 28.2, radiusKm: 15 };
    service.setViewport(moved);

    expect(sentFrames(socket)).toEqual([{ type: 'VIEWPORT', ...moved }]);
  });

  it('stores setViewport while connecting and sends the latest viewport on open', () => {
    const socket = connect();
    const moved: FleetViewport = { latitude: -26.5, longitude: 28.2, radiusKm: 15 };
    const newest: FleetViewport = { latitude: -26.6, longitude: 28.3, radiusKm: 15 };

    service.setViewport(moved);
    service.setViewport(newest);
    expect(socket.sent).toEqual([]);

    socket.simulateOpen();

    expect(sentFrames(socket)).toEqual([{ type: 'VIEWPORT', ...newest }]);
  });

  it('dispatches SNAPSHOT, LOCATION, REMOVED and ERROR frames on their streams', () => {
    const socket = connect();
    socket.simulateOpen();

    const snapshots: SnapshotFrame[] = [];
    const locations: LocationFrame[] = [];
    const removals: RemovedFrame[] = [];
    const errors: FleetErrorFrame[] = [];
    service.snapshots$.subscribe((frame) => snapshots.push(frame));
    service.locations$.subscribe((frame) => locations.push(frame));
    service.removals$.subscribe((frame) => removals.push(frame));
    service.errors$.subscribe((frame) => errors.push(frame));

    const snapshot: SnapshotFrame = { type: 'SNAPSHOT', locations: [location()] };
    const locationFrame: LocationFrame = { type: 'LOCATION', location: location({ driverId: 3 }) };
    const removed: RemovedFrame = { type: 'REMOVED', driverId: 2 };
    const error: FleetErrorFrame = {
      type: 'ERROR',
      code: 'STORAGE_UNAVAILABLE',
      message: 'Storage unavailable',
    };

    socket.simulateMessage(snapshot);
    socket.simulateMessage(locationFrame);
    socket.simulateMessage(removed);
    socket.simulateMessage(error);

    expect(snapshots).toEqual([snapshot]);
    expect(locations).toEqual([locationFrame]);
    expect(removals).toEqual([removed]);
    expect(errors).toEqual([error]);
    expect(service.connectionState()).toBe('connected');
    expect(socket.closeCodes).toEqual([]);
    expect(debugSpy).not.toHaveBeenCalled();
  });

  it('ignores malformed, unknown and non-text frames at debug without logging driver names', () => {
    const socket = connect();
    socket.simulateOpen();

    const snapshots: SnapshotFrame[] = [];
    const errors: FleetErrorFrame[] = [];
    service.snapshots$.subscribe((frame) => snapshots.push(frame));
    service.errors$.subscribe((frame) => errors.push(frame));

    socket.simulateMessage(
      JSON.stringify({ type: 'TYPING', driverName: 'Secret Driver', content: 'secret text' }),
    );
    socket.simulateMessage('{not json');
    socket.simulateMessage(JSON.stringify({ type: 'LOCATION', location: { driverId: 2 } }));
    socket.simulateMessage(JSON.stringify({ type: 'UNKNOWN_FRAME' }));
    socket.onmessage?.({ data: 42 } as unknown as MessageEvent);

    expect(snapshots).toEqual([]);
    expect(errors).toEqual([]);
    expect(debugSpy).toHaveBeenCalled();

    const logged = debugSpy.mock.calls.flat().map((value: unknown) => String(value));
    expect(logged.join(' ')).toContain('TYPING');
    expect(logged.join(' ')).toContain('UNKNOWN_FRAME');
    expect(logged.join(' ')).not.toContain('Secret Driver');
    expect(logged.join(' ')).not.toContain('secret text');
  });

  it('logs only the frame type when a send fails', () => {
    const socket = connect();
    socket.simulateOpen();
    const sendSpy = vi.spyOn(socket, 'send').mockImplementation(() => {
      throw new Error('socket failed');
    });

    service.setViewport({ latitude: -26.1, longitude: 28.1, radiusKm: 15 });
    sendSpy.mockRestore();

    const logged = debugSpy.mock.calls.flat().map((value: unknown) => String(value));
    expect(logged.join(' ')).toContain('VIEWPORT');
    expect(logged.join(' ')).not.toContain('latitude');
    expect(logged.join(' ')).not.toContain('-26.1');
  });

  it('reconnects after a retryable close with backoff, a fresh ticket and the newest viewport', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);

    const socket1 = connect(JOHANNESBURG_VIEWPORT, 'ticket-1');
    socket1.simulateOpen();
    socket1.simulateClose(1011);
    expect(service.connectionState()).toBe('reconnecting');

    const movedDuringReconnect: FleetViewport = {
      latitude: -26.5,
      longitude: 28.2,
      radiusKm: 15,
    };
    service.setViewport(movedDuringReconnect);
    expect(socket1.sent).toHaveLength(1);

    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    expectTicketRequest().flush(ticketResponse('ticket-2'));
    expect(FakeWebSocket.instances).toHaveLength(2);
    expect(FakeWebSocket.instances[1].url).toContain('ticket=ticket-2');
    expect(service.connectionState()).toBe('reconnecting');

    FakeWebSocket.instances[1].simulateOpen();
    expect(service.connectionState()).toBe('connected');
    expect(sentFrames(FakeWebSocket.instances[1])).toEqual([
      { type: 'VIEWPORT', ...movedDuringReconnect },
    ]);

    FakeWebSocket.instances[1].simulateClose(1011);
    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    expectTicketRequest().flush(ticketResponse('ticket-3'));
    expect(FakeWebSocket.instances).toHaveLength(3);
  });

  it('retries failed ticket requests with exponential backoff and gives up after five attempts', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);

    service.connect(JOHANNESBURG_VIEWPORT);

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

  it('stops retrying when the ticket endpoint returns 401', () => {
    vi.useFakeTimers();
    service.connect(JOHANNESBURG_VIEWPORT);
    expectTicketRequest().flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(service.connectionState()).toBe('offline');
    expect(service.errorMessage()).toBeNull();
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('stops with the forbidden message when the ticket endpoint returns 403', () => {
    vi.useFakeTimers();
    service.connect(JOHANNESBURG_VIEWPORT);
    expectTicketRequest().flush(null, { status: 403, statusText: 'Forbidden' });

    expect(service.connectionState()).toBe('error');
    expect(service.errorMessage()).toBe(FLEET_FORBIDDEN_MESSAGE);
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('retries with backoff when the ticket endpoint returns 500', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    service.connect(JOHANNESBURG_VIEWPORT);
    expectTicketRequest().flush(null, { status: 500, statusText: 'Server Error' });

    expect(service.connectionState()).toBe('reconnecting');
    vi.advanceTimersByTime(999);
    httpMock.expectNone(TICKETS_URL);
    vi.advanceTimersByTime(1);
    expectTicketRequest().flush(ticketResponse('ticket-2'));
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it('cancels a pending ticket request on disconnect', () => {
    service.connect(JOHANNESBURG_VIEWPORT);
    const request = expectTicketRequest();
    service.disconnect();

    expect(request.cancelled).toBe(true);
    expect(FakeWebSocket.instances).toHaveLength(0);
    expect(service.connectionState()).toBe('offline');
  });

  it('clears a pending reconnect timer on disconnect', () => {
    vi.useFakeTimers();
    vi.spyOn(Math, 'random').mockReturnValue(0.5);
    service.connect(JOHANNESBURG_VIEWPORT);
    expectTicketRequest().flush(null, { status: 500, statusText: 'Server Error' });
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
    expect(socket.sent).toHaveLength(2);

    TestBed.resetTestingModule();

    expect(socket.closeCodes).toEqual([1000]);
    expect(service.connectionState()).toBe('offline');
    vi.advanceTimersByTime(90_000);
    expect(socket.sent).toHaveLength(2);
    expect(socket.onmessage).toBeNull();
    expect(socket.onclose).toBeNull();
  });

  it('cancels a pending ticket request when the service is destroyed', () => {
    service.connect(JOHANNESBURG_VIEWPORT);
    const pending = expectTicketRequest();

    TestBed.resetTestingModule();

    expect(pending.cancelled).toBe(true);
    expect(FakeWebSocket.instances).toHaveLength(0);
    expect(service.connectionState()).toBe('offline');
  });
});
