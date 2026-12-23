import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  ActivatedRoute,
  ParamMap,
  Router,
  convertToParamMap,
  provideRouter,
} from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from '../../../core/auth/auth.models';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import { ConversationResponse, TicketResponse } from '../../../core/chat/chat.models';
import { PresenceStore } from '../../../core/presence/presence.store';
import { DriverChat } from './driver-chat';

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
const CONVERSATIONS_URL = `${environment.apiBaseUrl}/api/chat/conversations`;
const WS_BASE = environment.apiBaseUrl.replace(/^http/, 'ws');
const ROOM_ID = 'o42a1d3';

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

function conversation(overrides: Partial<ConversationResponse> = {}): ConversationResponse {
  return {
    roomId: ROOM_ID,
    orderId: 42,
    orderCode: 'SH0042',
    orderStatus: 'pending',
    deliveryStatus: 'pending',
    counterpart: { userId: 9, name: 'Anele Dlamini', role: 'admin' },
    lastMessagePreview: 'See you at the gate',
    lastMessageAt: '2026-12-18T10:05:00.000Z',
    counterpartOnline: true,
    createdAt: '2026-12-18T09:00:00.000Z',
    ...overrides,
  };
}

function expectedLocalTime(sentAt: string): string {
  const date = new Date(sentAt);
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
}

function normalizedText(element: Element | null | undefined): string {
  return (element?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

interface ChatContext {
  fixture: ComponentFixture<DriverChat>;
  root: HTMLElement;
  httpMock: HttpTestingController;
  navigate: ReturnType<typeof vi.spyOn>;
  queryParams: BehaviorSubject<ParamMap>;
  presenceStore: PresenceStore;
}

describe('DriverChat conversations', () => {
  let activeFixture: ComponentFixture<DriverChat> | null = null;
  let activeHttpMock: HttpTestingController | null = null;
  let fire: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    FakeWebSocket.instances = [];
    vi.stubGlobal('WebSocket', FakeWebSocket);
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    fire = vi.mocked(Swal.fire) as unknown as ReturnType<typeof vi.fn>;
  });

  afterEach(() => {
    try {
      activeFixture?.destroy();
    } catch {
      // Fixture may already be destroyed by the test.
    }
    activeFixture = null;
    if (vi.isFakeTimers()) {
      vi.clearAllTimers();
      vi.useRealTimers();
    }
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    localStorage.clear();
    sessionStorage.clear();
    activeHttpMock?.verify({ ignoreCancelled: true });
    activeHttpMock = null;
  });

  async function createChat(
    queryParams: Record<string, string> = {},
    conversations?: ConversationResponse[],
    flushConversations = true,
  ): Promise<ChatContext> {
    const queryParams$ = new BehaviorSubject<ParamMap>(convertToParamMap(queryParams));
    await TestBed.configureTestingModule({
      imports: [DriverChat],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: { queryParamMap: queryParams$.asObservable() },
        },
      ],
    }).compileComponents();
    const httpMock = TestBed.inject(HttpTestingController);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(DriverChat);
    fixture.detectChanges();
    if (flushConversations) {
      conversationsRequest(httpMock).flush(conversations ?? []);
      fixture.detectChanges();
    }
    await fixture.whenStable();
    activeFixture = fixture;
    activeHttpMock = httpMock;
    return {
      fixture,
      root: fixture.nativeElement as HTMLElement,
      httpMock,
      navigate,
      queryParams: queryParams$,
      presenceStore: TestBed.inject(PresenceStore),
    };
  }

  function conversationsRequest(httpMock: HttpTestingController): TestRequest {
    return httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === CONVERSATIONS_URL,
    );
  }

  function ticketRequest(httpMock: HttpTestingController): TestRequest {
    return httpMock.expectOne(
      (request) => request.method === 'POST' && request.url === TICKETS_URL,
    );
  }

  function openChat(ctx: ChatContext): FakeWebSocket {
    const request = ticketRequest(ctx.httpMock);
    request.flush({
      ticket: 'ticket-1',
      roomId: ROOM_ID,
      expiresInSeconds: 30,
    } satisfies TicketResponse);
    const socket = FakeWebSocket.last();
    socket.emitOpen();
    ctx.fixture.detectChanges();
    return socket;
  }

  function pushFrame(ctx: ChatContext, socket: FakeWebSocket, frame: unknown): void {
    socket.emitMessage(JSON.stringify(frame));
    ctx.fixture.detectChanges();
  }

  const conversationItems = (root: HTMLElement): HTMLElement[] =>
    Array.from(root.querySelectorAll<HTMLElement>('.conversation-item'));

  const headerDot = (root: HTMLElement): Element | null =>
    root.querySelector('.thread-title .online-dot');

  it('renders conversations with order, counterpart, preview, time, and live online dots', async () => {
    const first = conversation();
    const second = conversation({
      roomId: 'o43a2d7',
      orderId: 43,
      orderCode: 'SH0043',
      counterpart: { userId: 5, name: 'Bongani Nkosi', role: 'admin' },
      lastMessagePreview: null,
      lastMessageAt: null,
      counterpartOnline: false,
    });
    const ctx = await createChat({}, [first, second]);

    expect(normalizedText(ctx.root.querySelector('.conversation-panel-header span'))).toBe(
      'Conversations',
    );
    let items = conversationItems(ctx.root);
    expect(items).toHaveLength(2);
    expect(normalizedText(items[0])).toContain('SH0042');
    expect(normalizedText(items[0])).toContain('Anele Dlamini');
    expect(normalizedText(items[0])).toContain('See you at the gate');
    expect(normalizedText(items[0].querySelector('.conversation-time'))).toBe(
      expectedLocalTime(first.lastMessageAt as string),
    );
    expect(normalizedText(items[1])).toContain('SH0043');
    expect(normalizedText(items[1])).toContain('Bongani Nkosi');
    expect(normalizedText(items[1])).toContain('No messages yet');
    expect(normalizedText(items[1].querySelector('.conversation-time'))).toBe('');
    expect(items.some((item) => item.classList.contains('active'))).toBe(false);
    expect(ctx.root.querySelectorAll('.conversation-item .online-dot')).toHaveLength(0);

    ctx.presenceStore.setOnlineUsers(['9']);
    ctx.fixture.detectChanges();
    items = conversationItems(ctx.root);
    expect(items[0].querySelector('.online-dot')).not.toBeNull();
    expect(items[1].querySelector('.online-dot')).toBeNull();

    expect(normalizedText(ctx.root.querySelector('.thread-empty'))).toContain(
      'Select a conversation to start chatting.',
    );
    expect(ctx.root.querySelector('.thread-header')).toBeNull();
  });

  it('shows the empty conversation state when there are no conversations', async () => {
    const ctx = await createChat({}, []);

    expect(conversationItems(ctx.root)).toHaveLength(0);
    expect(normalizedText(ctx.root.querySelector('.conversation-empty'))).toBe(
      'No conversations yet.',
    );
    expect(normalizedText(ctx.root.querySelector('.thread-empty'))).toContain(
      'Select a conversation to start chatting.',
    );
  });

  it('navigates with the room query param when selecting a conversation', async () => {
    const ctx = await createChat({}, [conversation()]);

    const button = conversationItems(ctx.root)[0] as HTMLButtonElement;
    expect(button.tagName).toBe('BUTTON');
    button.click();
    ctx.fixture.detectChanges();

    expect(ctx.navigate).toHaveBeenCalledTimes(1);
    expect(ctx.navigate).toHaveBeenCalledWith(['/driver/chat'], {
      queryParams: { room: ROOM_ID },
    });
  });

  it('shows the order header, live dot, connection state, and active conversation', async () => {
    const ctx = await createChat({ room: ROOM_ID }, [conversation()]);
    const socket = openChat(ctx);

    expect(socket.url).toBe(`${WS_BASE}/chat?room=${ROOM_ID}&ticket=ticket-1`);
    expect(normalizedText(ctx.root.querySelector('.thread-title strong'))).toBe(
      'SH0042 · Anele Dlamini',
    );
    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('connected');
    expect(headerDot(ctx.root)).toBeNull();

    const items = conversationItems(ctx.root);
    expect(items).toHaveLength(1);
    expect(items[0].classList.contains('active')).toBe(true);
    expect(items[0].getAttribute('aria-current')).toBe('true');

    ctx.presenceStore.setOnlineUsers(['9']);
    ctx.fixture.detectChanges();
    expect(headerDot(ctx.root)).not.toBeNull();
    expect(items[0].querySelector('.online-dot')).not.toBeNull();

    items[0].click();
    expect(ctx.navigate).not.toHaveBeenCalled();
  });

  it('updates counterpart dots from room presence frames and store presence events', async () => {
    const ctx = await createChat({ room: ROOM_ID }, [conversation()]);
    const socket = openChat(ctx);

    pushFrame(ctx, socket, { type: 'ONLINE_USERS', userIds: ['7', '9'] });
    expect(ctx.presenceStore.onlineUserIds()).toEqual(['7', '9']);
    expect(headerDot(ctx.root)).not.toBeNull();
    expect(conversationItems(ctx.root)[0].querySelector('.online-dot')).not.toBeNull();

    pushFrame(ctx, socket, { type: 'PRESENCE', event: 'OFFLINE', userId: '9' });
    expect(headerDot(ctx.root)).toBeNull();
    expect(conversationItems(ctx.root)[0].querySelector('.online-dot')).toBeNull();

    pushFrame(ctx, socket, { type: 'PRESENCE', event: 'ONLINE', userId: '9' });
    expect(headerDot(ctx.root)).not.toBeNull();
    expect(conversationItems(ctx.root)[0].querySelector('.online-dot')).not.toBeNull();

    pushFrame(ctx, socket, { type: 'ONLINE_USERS', userIds: ['7'] });
    expect(headerDot(ctx.root)).toBeNull();
    expect(conversationItems(ctx.root)[0].querySelector('.online-dot')).toBeNull();
  });

  it('shows the Conversation header fallback until metadata loads', async () => {
    const ctx = await createChat({ room: ROOM_ID }, undefined, false);

    expect(normalizedText(ctx.root.querySelector('.thread-title strong'))).toBe('Conversation');
    expect(conversationItems(ctx.root)).toHaveLength(0);

    conversationsRequest(ctx.httpMock).flush([conversation()]);
    ctx.fixture.detectChanges();

    expect(normalizedText(ctx.root.querySelector('.thread-title strong'))).toBe(
      'SH0042 · Anele Dlamini',
    );
    expect(conversationItems(ctx.root)).toHaveLength(1);
    expect(conversationItems(ctx.root)[0].classList.contains('active')).toBe(true);
  });

  it('shows a non-401 conversation load failure toast and keeps the previous list', async () => {
    const ctx = await createChat({}, [conversation()]);
    expect(conversationItems(ctx.root)).toHaveLength(1);

    ctx.presenceStore.refreshConversations();
    conversationsRequest(ctx.httpMock).flush(
      { title: 'Internal Server Error', status: 500, detail: 'Chat storage unavailable' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    ctx.fixture.detectChanges();

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Chat storage unavailable' }),
    );
    expect(conversationItems(ctx.root)).toHaveLength(1);
  });
});
