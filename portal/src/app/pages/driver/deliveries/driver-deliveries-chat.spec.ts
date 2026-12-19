import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from '../../../core/auth/auth.models';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import { ChatRoomResponse, ConversationResponse } from '../../../core/chat/chat.models';
import { DriverOrderResponse } from '../../../core/driver/driver.models';
import { PresenceStore } from '../../../core/presence/presence.store';
import { DriverDeliveries } from './driver-deliveries';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const ORDERS_URL = `${environment.apiBaseUrl}/api/driver/orders`;
const ROOMS_URL = `${environment.apiBaseUrl}/api/chat/rooms`;
const CONVERSATIONS_URL = `${environment.apiBaseUrl}/api/chat/conversations`;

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

function driverOrder(overrides: Partial<DriverOrderResponse> = {}): DriverOrderResponse {
  return {
    id: 1,
    code: 'SH0001',
    customerName: 'Naledi Khumalo',
    customerPhone: '082 555 0101',
    status: 'pending',
    deliveryStatus: 'pending',
    paymentMethodName: 'Cash on Delivery',
    packageTypeName: 'Standard',
    total: 113,
    weight: 5.5,
    pickupDate: '2026-12-20',
    pickupTime: '08:00',
    deliveryDate: '2026-12-20',
    deliveryTime: '14:00',
    note: 'Call on arrival',
    pickupStop: null,
    deliveryStop: null,
    images: [],
    completedAt: null,
    createdAt: '2026-12-18T10:00:00',
    ...overrides,
  };
}

function conversation(overrides: Partial<ConversationResponse> = {}): ConversationResponse {
  return {
    roomId: 'o1a1d7',
    orderId: 1,
    orderCode: 'SH0001',
    orderStatus: 'pending',
    deliveryStatus: 'pending',
    counterpart: { userId: 9, name: 'Anele Dlamini', role: 'admin' },
    lastMessagePreview: 'On my way',
    lastMessageAt: '2026-12-18T10:00:00.000Z',
    counterpartOnline: true,
    createdAt: '2026-12-18T09:00:00.000Z',
    ...overrides,
  };
}

function room(overrides: Partial<ChatRoomResponse> = {}): ChatRoomResponse {
  return {
    roomId: 'o1a1d7',
    orderId: 1,
    orderCode: 'SH0001',
    counterpart: { userId: 9, name: 'Anele Dlamini', role: 'admin' },
    counterpartOnline: true,
    createdAt: '2026-12-18T09:00:00.000Z',
    ...overrides,
  };
}

describe('DriverDeliveries chat action', () => {
  let fixture: ComponentFixture<DriverDeliveries> | undefined;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: ReturnType<typeof vi.fn>;
  let presenceStore: PresenceStore;
  let token: string;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    token = makeToken();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    await TestBed.configureTestingModule({
      imports: [DriverDeliveries],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fire = vi.mocked(Swal.fire) as unknown as ReturnType<typeof vi.fn>;
    presenceStore = TestBed.inject(PresenceStore);
  });

  afterEach(() => {
    try {
      fixture?.destroy();
    } catch {
      // Fixture may already be destroyed by the test.
    }
    fixture = undefined;
    vi.restoreAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  const ordersRequest = () =>
    httpMock.expectOne((request) => request.method === 'GET' && request.url === ORDERS_URL);

  const conversationsRequest = () =>
    httpMock.expectOne((request) => request.method === 'GET' && request.url === CONVERSATIONS_URL);

  const roomsRequest = () =>
    httpMock.expectOne((request) => request.method === 'POST' && request.url === ROOMS_URL);

  const render = (orders: DriverOrderResponse[]): void => {
    fixture = TestBed.createComponent(DriverDeliveries);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
    ordersRequest().flush(orders);
    fixture.detectChanges();
  };

  const cardFor = (code: string): HTMLElement =>
    Array.from(root.querySelectorAll<HTMLElement>('.delivery-card')).find(
      (card) => card.querySelector('h3')?.textContent?.trim() === code,
    ) as HTMLElement;

  const chatButton = (code: string): HTMLButtonElement =>
    cardFor(code).querySelector<HTMLButtonElement>('.chat-btn') as HTMLButtonElement;

  const hasOnlineDot = (code: string): boolean =>
    cardFor(code).querySelector('.chat-btn .online-dot') !== null;

  it('renders an enabled message icon on every card including completed deliveries', () => {
    render([
      driverOrder({ id: 1, code: 'SH0001' }),
      driverOrder({
        id: 2,
        code: 'SH0002',
        deliveryStatus: 'completed',
        completedAt: '2026-12-18T12:00:00',
      }),
    ]);

    expect(root.querySelectorAll('.chat-btn')).toHaveLength(2);
    for (const code of ['SH0001', 'SH0002']) {
      const button = chatButton(code);
      expect(button).not.toBeNull();
      expect(button.disabled).toBe(false);
      expect(button.querySelector('.fa-comments')).not.toBeNull();
      expect(button.getAttribute('aria-label')).toBe(`Chat about delivery ${code}`);
      expect(button.getAttribute('title')).toBe(`Chat about delivery ${code}`);
    }
  });

  it('creates a room, disables while pending, refreshes conversations, and navigates with the room', () => {
    render([driverOrder({ id: 1, code: 'SH0001' }), driverOrder({ id: 2, code: 'SH0002' })]);

    chatButton('SH0001').click();
    chatButton('SH0002').click();
    fixture?.detectChanges();

    expect(chatButton('SH0001').disabled).toBe(true);
    expect(chatButton('SH0002').disabled).toBe(false);
    const requests = httpMock.match(
      (request) => request.method === 'POST' && request.url === ROOMS_URL,
    );
    expect(requests).toHaveLength(1);
    expect(requests[0].request.body).toEqual({ orderId: 1 });
    expect(requests[0].request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    expect(navigate).not.toHaveBeenCalled();

    requests[0].flush(room({ roomId: 'o1a1d7' }));
    fixture?.detectChanges();

    expect(navigate).toHaveBeenCalledWith(['/driver/chat'], {
      queryParams: { room: 'o1a1d7' },
    });
    conversationsRequest().flush([]);
    expect(chatButton('SH0001').disabled).toBe(false);
    expect(chatButton('SH0002').disabled).toBe(false);
  });

  it('shows the ProblemDetail toast and stays on the page when creating a room fails', () => {
    render([driverOrder({ id: 1, code: 'SH0001' })]);

    chatButton('SH0001').click();
    roomsRequest().flush(
      { title: 'Conflict', status: 409, detail: 'Order has no assigned driver' },
      { status: 409, statusText: 'Conflict' },
    );
    fixture?.detectChanges();

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Order has no assigned driver' }),
    );
    expect(navigate).not.toHaveBeenCalled();
    expect(chatButton('SH0001').disabled).toBe(false);
    httpMock.expectNone(CONVERSATIONS_URL);
  });

  it('uses the fallback toast when the room creation error has no detail', () => {
    render([driverOrder({ id: 1, code: 'SH0001' })]);

    chatButton('SH0001').click();
    roomsRequest().flush(
      { title: 'Internal Server Error', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture?.detectChanges();

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Could not open chat. Please try again.',
      }),
    );
  });

  it('skips the component error toast on 401 and leaves navigation to the interceptor', () => {
    render([driverOrder({ id: 1, code: 'SH0001' })]);

    chatButton('SH0001').click();
    roomsRequest().flush(
      { title: 'Unauthorized', status: 401, detail: 'Invalid or expired token' },
      { status: 401, statusText: 'Unauthorized' },
    );
    fixture?.detectChanges();

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'warning',
        titleText: 'Your session has expired. Please log in again.',
      }),
    );
    expect(fire).not.toHaveBeenCalledWith(expect.objectContaining({ icon: 'error' }));
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(navigate).not.toHaveBeenCalledWith(['/driver/chat'], expect.anything());
    expect(chatButton('SH0001').disabled).toBe(false);
  });

  it('shows and updates the online dot when any admin counterpart for an order is online', () => {
    render([driverOrder({ id: 1, code: 'SH0001' }), driverOrder({ id: 2, code: 'SH0002' })]);

    presenceStore.refreshConversations();
    conversationsRequest().flush([
      conversation({
        roomId: 'o1a9d7',
        orderId: 1,
        counterpart: { userId: 9, name: 'Anele Dlamini', role: 'admin' },
      }),
      conversation({
        roomId: 'o1a8d7',
        orderId: 1,
        counterpart: { userId: 8, name: 'Bongani Nkosi', role: 'admin' },
      }),
      conversation({
        roomId: 'o2a5d7',
        orderId: 2,
        orderCode: 'SH0002',
        counterpart: { userId: 5, name: 'Thandi Mokoena', role: 'admin' },
      }),
    ]);
    fixture?.detectChanges();
    expect(hasOnlineDot('SH0001')).toBe(false);
    expect(hasOnlineDot('SH0002')).toBe(false);

    presenceStore.setOnlineUsers(['8']);
    fixture?.detectChanges();
    expect(hasOnlineDot('SH0001')).toBe(true);
    expect(hasOnlineDot('SH0002')).toBe(false);

    presenceStore.setOnlineUsers(['8', '5']);
    fixture?.detectChanges();
    expect(hasOnlineDot('SH0001')).toBe(true);
    expect(hasOnlineDot('SH0002')).toBe(true);

    presenceStore.setOnlineUsers([]);
    fixture?.detectChanges();
    expect(hasOnlineDot('SH0001')).toBe(false);
    expect(hasOnlineDot('SH0002')).toBe(false);
  });
});
