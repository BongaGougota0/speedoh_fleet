import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../environments/environment';
import { authInterceptor } from '../auth/auth.interceptor';
import { ConversationResponse } from '../chat/chat.models';
import { CONVERSATIONS_ERROR_FALLBACK, PresenceStore } from './presence.store';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const CONVERSATIONS_URL = `${environment.apiBaseUrl}/api/chat/conversations`;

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

describe('PresenceStore', () => {
  let store: PresenceStore;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    store = TestBed.inject(PresenceStore);
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fire = vi.mocked(Swal.fire) as unknown as ReturnType<typeof vi.fn>;
  });

  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  const expectConversationsRequest = () =>
    httpMock.expectOne((request) => request.method === 'GET' && request.url === CONVERSATIONS_URL);

  it('loads conversations, tracks loading, and filters rooms by order', () => {
    expect(store.conversations()).toEqual([]);
    expect(store.conversationsLoading()).toBe(false);

    store.refreshConversations();
    expect(store.conversationsLoading()).toBe(true);

    const conversations = [
      conversation({ roomId: 'o42a1d3' }),
      conversation({
        roomId: 'o42a2d3',
        counterpart: { userId: 2, name: 'Bongani', role: 'admin' },
      }),
      conversation({ roomId: 'o43a1d7', orderId: 43, orderCode: 'SH0043' }),
    ];
    expectConversationsRequest().flush(conversations);

    expect(store.conversationsLoading()).toBe(false);
    expect(store.conversations()).toEqual(conversations);
    expect(store.roomsForOrder(42).map((item) => item.roomId)).toEqual(['o42a1d3', 'o42a2d3']);
    expect(store.roomsForOrder(43).map((item) => item.roomId)).toEqual(['o43a1d7']);
    expect(store.roomsForOrder(99)).toEqual([]);
  });

  it('cancels the in-flight conversation request when refreshed again', () => {
    store.refreshConversations();
    const first = expectConversationsRequest();

    store.refreshConversations();
    expect(first.cancelled).toBe(true);
    expect(store.conversationsLoading()).toBe(true);

    const second = expectConversationsRequest();
    const updated = [conversation({ roomId: 'o42a1d3' })];
    second.flush(updated);

    expect(store.conversationsLoading()).toBe(false);
    expect(store.conversations()).toEqual(updated);
  });

  it('keeps the previous list and shows the detail toast on a non-401 failure', () => {
    const previous = [conversation()];
    store.refreshConversations();
    expectConversationsRequest().flush(previous);

    store.refreshConversations();
    expectConversationsRequest().flush(
      { title: 'Internal Server Error', status: 500, detail: 'Chat storage unavailable' },
      { status: 500, statusText: 'Internal Server Error' },
    );

    expect(store.conversations()).toEqual(previous);
    expect(store.conversationsLoading()).toBe(false);
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Chat storage unavailable' }),
    );
  });

  it('uses the fallback conversation toast when the failure has no detail', () => {
    store.refreshConversations();
    expectConversationsRequest().flush(
      { title: 'Internal Server Error', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: CONVERSATIONS_ERROR_FALLBACK }),
    );
  });

  it('skips the component error toast on 401 and lets the interceptor handle expiry', () => {
    const previous = [conversation()];
    store.refreshConversations();
    expectConversationsRequest().flush(previous);

    store.refreshConversations();
    expectConversationsRequest().flush(
      { title: 'Unauthorized', status: 401, detail: 'Invalid or expired token' },
      { status: 401, statusText: 'Unauthorized' },
    );

    expect(store.conversations()).toEqual(previous);
    expect(store.conversationsLoading()).toBe(false);
    expect(fire).not.toHaveBeenCalledWith(expect.objectContaining({ icon: 'error' }));
    expect(fire).toHaveBeenCalledWith(expect.objectContaining({ icon: 'warning' }));
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('reports online status for numeric user ids and false for null or undefined', () => {
    expect(store.isOnline(7)).toBe(false);
    store.setOnlineUsers(['7', '9']);
    expect(store.onlineUserIds()).toEqual(['7', '9']);
    expect(store.isOnline(7)).toBe(true);
    expect(store.isOnline('7')).toBe(true);
    expect(store.isOnline(9)).toBe(true);
    expect(store.isOnline(8)).toBe(false);
    expect(store.isOnline(null)).toBe(false);
    expect(store.isOnline(undefined)).toBe(false);
  });

  it('applies presence events idempotently and ignores blank user ids', () => {
    store.setOnlineUsers(['7']);

    store.applyPresence('ONLINE', '9');
    store.applyPresence('ONLINE', '9');
    expect(store.onlineUserIds()).toEqual(['7', '9']);

    store.applyPresence('OFFLINE', '7');
    store.applyPresence('OFFLINE', '7');
    store.applyPresence('OFFLINE', '55');
    expect(store.onlineUserIds()).toEqual(['9']);

    store.applyPresence('ONLINE', '');
    expect(store.onlineUserIds()).toEqual(['9']);
  });

  it('adds listed users and removes known participants absent from a room snapshot', () => {
    store.setOnlineUsers(['1', '2', '7']);

    store.applyRoomOnlineUsers(['7', '3'], ['7', '1']);

    expect([...store.onlineUserIds()].sort()).toEqual(['2', '3', '7']);
    expect(store.isOnline(1)).toBe(false);
    expect(store.isOnline(3)).toBe(true);
  });

  it('counts distinct online counterparts across conversations', () => {
    store.refreshConversations();
    expectConversationsRequest().flush([
      conversation({ roomId: 'o1a1d7' }),
      conversation({
        roomId: 'o2a1d7',
        orderId: 2,
        counterpart: { userId: 1, name: 'Anele Dlamini', role: 'admin' },
      }),
      conversation({
        roomId: 'o3a2d7',
        orderId: 3,
        counterpart: { userId: 2, name: 'Bongani', role: 'admin' },
      }),
    ]);

    expect(store.onlineCounterpartCount()).toBe(0);
    store.setOnlineUsers(['1', '2', '3']);
    expect(store.onlineCounterpartCount()).toBe(2);
    store.setOnlineUsers(['1']);
    expect(store.onlineCounterpartCount()).toBe(1);
    store.clearOnlineUsers();
    expect(store.onlineCounterpartCount()).toBe(0);
    expect(store.onlineUserIds()).toEqual([]);
  });

  it('clears conversations, loading, online users, and cancels an in-flight request', () => {
    store.setOnlineUsers(['7']);
    store.refreshConversations();
    const pending = expectConversationsRequest();

    store.clear();

    expect(pending.cancelled).toBe(true);
    expect(store.conversations()).toEqual([]);
    expect(store.conversationsLoading()).toBe(false);
    expect(store.onlineUserIds()).toEqual([]);
  });
});
