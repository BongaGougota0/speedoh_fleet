import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import { ConversationResponse, PresenceEvent } from '../chat/chat.models';
import { ToastService } from '../toast/toast.service';
import { PresenceSocketService } from './presence-socket.service';
import { PresenceStore } from './presence.store';

const CONVERSATIONS_URL = `${environment.apiBaseUrl}/api/chat/conversations`;

function conversation(overrides: Partial<ConversationResponse> = {}): ConversationResponse {
  return {
    roomId: 'o42a1d3',
    orderId: 42,
    orderCode: 'SH0042',
    orderStatus: 'successful',
    deliveryStatus: 'pending',
    counterpart: { userId: 3, name: 'Sipho Ndlovu', role: 'driver' },
    lastMessagePreview: 'On my way',
    lastMessageAt: '2026-12-18T14:03:22Z',
    counterpartOnline: true,
    createdAt: '2026-12-18T13:00:00Z',
    ...overrides,
  };
}

class StubPresenceSocket {
  private readonly online = signal<ReadonlySet<string>>(new Set<string>());
  readonly onlineUserIds = this.online.asReadonly();
  readonly start = vi.fn();
  readonly stop = vi.fn(() => this.online.set(new Set<string>()));
  readonly applyPresence = vi.fn((event: PresenceEvent, userId: string) => {
    this.online.update((current) => {
      const next = new Set(current);
      if (event === 'ONLINE') next.add(userId);
      else next.delete(userId);
      return next;
    });
  });
}

describe('PresenceStore', () => {
  let store: PresenceStore;
  let httpMock: HttpTestingController;
  let socket: StubPresenceSocket;
  let toastError: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    vi.clearAllMocks();
    socket = new StubPresenceSocket();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: PresenceSocketService, useValue: socket },
      ],
    });
    store = TestBed.inject(PresenceStore);
    httpMock = TestBed.inject(HttpTestingController);
    toastError = vi.spyOn(TestBed.inject(ToastService), 'error').mockImplementation(() => {});
  });

  afterEach(() => {
    store.stop();
    vi.restoreAllMocks();
    httpMock.verify({ ignoreCancelled: true });
  });

  const conversationsRequest = () =>
    httpMock.expectOne(
      (candidate) => candidate.method === 'GET' && candidate.url === CONVERSATIONS_URL,
    );

  it('start starts the presence socket and loads conversations only once', () => {
    store.start();
    expect(socket.start).toHaveBeenCalledTimes(1);
    store.start();
    store.ensureConversationsLoaded();

    const request = conversationsRequest();
    request.flush([conversation()]);
    expect(store.conversations()).toHaveLength(1);

    store.ensureConversationsLoaded();
    httpMock.expectNone(CONVERSATIONS_URL);
  });

  it('queues a single follow-up refresh while a load is in flight', () => {
    store.refreshConversations();
    store.refreshConversations();
    store.refreshConversations();

    const first = conversationsRequest();
    first.flush([conversation()]);
    expect(store.conversations()).toHaveLength(1);

    const second = conversationsRequest();
    second.flush([conversation({ lastMessagePreview: 'Updated' })]);
    expect(store.conversations()[0].lastMessagePreview).toBe('Updated');

    httpMock.expectNone(CONVERSATIONS_URL);
    expect(store.loading()).toBe(false);
  });

  it('tracks distinct online counterparts and isOnline string/null handling', () => {
    store.refreshConversations();
    conversationsRequest().flush([
      conversation({ roomId: 'o42a1d3', orderId: 42, counterpart: { userId: 3, name: 'Sipho', role: 'driver' } }),
      conversation({ roomId: 'o43a1d3', orderId: 43, counterpart: { userId: 3, name: 'Sipho', role: 'driver' } }),
      conversation({ roomId: 'o44a1d4', orderId: 44, counterpart: { userId: 4, name: 'Lerato', role: 'driver' } }),
    ]);

    expect(store.onlineCounterpartCount()).toBe(0);
    expect(store.isOnline(3)).toBe(false);
    expect(store.isOnline(null)).toBe(false);
    expect(store.isOnline(undefined)).toBe(false);

    store.applyPresence('ONLINE', '3');
    expect(store.isOnline(3)).toBe(true);
    expect(store.onlineCounterpartCount()).toBe(1);

    socket.applyPresence('ONLINE', '4');
    expect(store.isOnline(4)).toBe(true);
    expect(store.onlineCounterpartCount()).toBe(2);

    store.applyPresence('ONLINE', '99');
    expect(store.onlineCounterpartCount()).toBe(2);

    store.applyPresence('OFFLINE', '3');
    expect(store.onlineCounterpartCount()).toBe(1);
  });

  it('filters conversations by order with roomsForOrder', () => {
    store.refreshConversations();
    conversationsRequest().flush([
      conversation({ roomId: 'o42a1d3', orderId: 42 }),
      conversation({ roomId: 'o43a1d4', orderId: 43 }),
      conversation({ roomId: 'o42a5d3', orderId: 42 }),
    ]);

    expect(store.roomsForOrder(42).map((item) => item.roomId)).toEqual(['o42a1d3', 'o42a5d3']);
    expect(store.roomsForOrder(99)).toEqual([]);
  });

  it('keeps the previous list and toasts the ProblemDetail detail on non-401 failures', () => {
    store.refreshConversations();
    conversationsRequest().flush([conversation()]);

    store.refreshConversations();
    conversationsRequest().flush(
      { title: 'Internal Server Error', status: 500, detail: 'Conversations unavailable' },
      { status: 500, statusText: 'Internal Server Error' },
    );

    expect(store.conversations()).toHaveLength(1);
    expect(store.loading()).toBe(false);
    expect(toastError).toHaveBeenCalledWith('Conversations unavailable');
  });

  it('uses the fallback message and skips the toast for 401 failures', () => {
    store.refreshConversations();
    conversationsRequest().flush(
      { title: 'Internal Server Error', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );
    expect(toastError).toHaveBeenCalledWith('Could not load conversations.');

    toastError.mockClear();
    store.refreshConversations();
    conversationsRequest().flush(
      { title: 'Unauthorized', status: 401 },
      { status: 401, statusText: 'Unauthorized' },
    );
    expect(toastError).not.toHaveBeenCalled();
    expect(store.loading()).toBe(false);
  });

  it('stop stops the socket, cancels an in-flight load and resets state', () => {
    store.refreshConversations();
    conversationsRequest().flush([conversation()]);
    store.applyPresence('ONLINE', '3');

    store.refreshConversations();
    const pending = conversationsRequest();
    store.stop();

    expect(socket.stop).toHaveBeenCalled();
    expect(pending.cancelled).toBe(true);
    expect(store.conversations()).toEqual([]);
    expect(store.loading()).toBe(false);
    expect(store.onlineUserIds().size).toBe(0);
    expect(toastError).not.toHaveBeenCalled();
  });
});
