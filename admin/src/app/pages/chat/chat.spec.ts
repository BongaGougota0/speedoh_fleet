import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  ActivatedRoute,
  ParamMap,
  Router,
  convertToParamMap,
  provideRouter,
} from '@angular/router';
import { BehaviorSubject, Observable, of } from 'rxjs';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from '../../core/auth/auth.models';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { AuthService } from '../../core/auth/auth.service';
import { ChatMessage, ConversationResponse } from '../../core/chat/chat.models';
import { FakeWebSocket } from '../../core/chat/testing/fake-websocket';
import { PresenceStore } from '../../core/presence/presence.store';
import { Chat } from './chat';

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

function base64UrlEncode(value: string): string {
  const bytes = new TextEncoder().encode(value);
  let binary = '';
  bytes.forEach((byte) => {
    binary += String.fromCharCode(byte);
  });
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function makeToken(overrides: Record<string, unknown> = {}): string {
  const nowSeconds = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const payload = base64UrlEncode(
    JSON.stringify({
      sub: '1',
      email: 'admin@speedoh.co.za',
      name: 'Nandi Mokoena',
      roles: ['admin'],
      exp: nowSeconds + 3600,
      ...overrides,
    }),
  );
  return `${header}.${payload}.signature`;
}

function chatMessage(overrides: Partial<ChatMessage> = {}): ChatMessage {
  return {
    id: 'm1',
    roomId: ROOM_ID,
    senderId: '2',
    content: 'Hello',
    sentAt: '2026-12-18T14:03:22.123Z',
    ...overrides,
  };
}

function conversation(overrides: Partial<ConversationResponse> = {}): ConversationResponse {
  return {
    roomId: ROOM_ID,
    orderId: 42,
    orderCode: 'SH0042',
    orderStatus: 'successful',
    deliveryStatus: 'pending',
    counterpart: { userId: 2, name: 'Sipho Ndlovu', role: 'driver' },
    lastMessagePreview: 'On my way',
    lastMessageAt: '2026-12-18T14:03:22.123Z',
    counterpartOnline: true,
    createdAt: '2026-12-18T13:00:00Z',
    ...overrides,
  };
}

function formatLocalTime(iso: string): string {
  const date = new Date(iso);
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
}

interface SetupOptions {
  room?: string;
  token?: string | null;
  queryParamMap?: Observable<ParamMap>;
}

describe('Chat', () => {
  let fixture: ComponentFixture<Chat>;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let auth: AuthService;
  let presenceStore: PresenceStore;
  let navigate: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    vi.spyOn(console, 'debug').mockImplementation(() => {});
  });

  afterEach(() => {
    fixture?.destroy();
    vi.useRealTimers();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    localStorage.clear();
    sessionStorage.clear();
    httpMock?.verify({ ignoreCancelled: true });
  });

  const setup = async (options: SetupOptions = {}): Promise<void> => {
    FakeWebSocket.reset();
    vi.stubGlobal('WebSocket', FakeWebSocket);
    const token = options.token === undefined ? makeToken() : options.token;
    if (token !== null) localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);

    const queryParamMap =
      options.queryParamMap ??
      of(convertToParamMap(options.room === undefined ? {} : { room: options.room }));

    await TestBed.configureTestingModule({
      imports: [Chat],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        {
          provide: ActivatedRoute,
          useValue: {
            queryParamMap,
            snapshot: { queryParamMap: convertToParamMap({}) },
          } as unknown as ActivatedRoute,
        },
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    presenceStore = TestBed.inject(PresenceStore);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(Chat);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  };

  const conversationsRequest = () =>
    httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === CONVERSATIONS_URL,
    );

  const flushConversations = (list: ConversationResponse[] = []): void => {
    conversationsRequest().flush(list);
    fixture.detectChanges();
  };

  const ticketRequest = () =>
    httpMock.expectOne((request) => request.method === 'POST' && request.url === TICKETS_URL);

  const connect = (room = ROOM_ID, ticket = 'ticket-1'): FakeWebSocket => {
    ticketRequest().flush({ ticket, roomId: room, expiresInSeconds: 30 });
    fixture.detectChanges();
    const socket = FakeWebSocket.instances[FakeWebSocket.instances.length - 1];
    socket.simulateOpen();
    fixture.detectChanges();
    return socket;
  };

  const normalizedText = (element: Element | null | undefined): string =>
    (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

  const messageInput = (): HTMLInputElement =>
    root.querySelector<HTMLInputElement>('.composer input') as HTMLInputElement;

  const sendButton = (): HTMLButtonElement =>
    root.querySelector<HTMLButtonElement>('.composer button') as HTMLButtonElement;

  const typeMessage = (value: string): void => {
    const input = messageInput();
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  };

  const submitComposer = (): Event => {
    const form = root.querySelector<HTMLFormElement>('.composer') as HTMLFormElement;
    const event = new Event('submit', { bubbles: true, cancelable: true });
    form.dispatchEvent(event);
    fixture.detectChanges();
    return event;
  };

  const messageElements = (): HTMLElement[] =>
    Array.from(root.querySelectorAll<HTMLElement>('.message'));

  const errorTexts = (): string[] =>
    Array.from(root.querySelectorAll<HTMLElement>('.composer-error')).map(normalizedText);

  const stateText = (): string => normalizedText(root.querySelector('.connection-state'));

  const conversationItems = (): HTMLButtonElement[] =>
    Array.from(root.querySelectorAll<HTMLButtonElement>('.conversation-item'));

  const chatLink = (): HTMLAnchorElement =>
    root.querySelector<HTMLAnchorElement>('.menu a[href="/chat"]') as HTMLAnchorElement;

  it('renders inside the dashboard shell with Chat active, an empty conversation list and the no-room prompt', async () => {
    await setup();
    flushConversations();

    const details = Array.from(root.querySelectorAll<HTMLDetailsElement>('details'));
    expect(details).toHaveLength(2);
    expect(details[0].open).toBe(false);
    expect(details[1].open).toBe(false);
    expect(chatLink().classList.contains('active')).toBe(true);
    expect(chatLink().getAttribute('aria-current')).toBe('page');
    expect(chatLink().querySelector('.fa-comments')).not.toBeNull();
    const ordersLink = Array.from(root.querySelectorAll<HTMLAnchorElement>('.submenu a')).find(
      (link) => link.textContent?.trim() === 'Orders',
    );
    expect(ordersLink?.classList.contains('active')).toBe(false);
    expect(root.querySelector('.toolbar h2')?.textContent?.trim()).toBe('Chat');

    expect(root.querySelector('.card.chat-shell')).not.toBeNull();
    expect(root.querySelector('.conversation-panel')).not.toBeNull();
    expect(normalizedText(root.querySelector('.conversation-panel .empty'))).toBe(
      'No conversations yet.',
    );
    expect(root.querySelector('.thread-panel.no-room')).not.toBeNull();
    expect(normalizedText(root.querySelector('.thread-panel.no-room'))).toBe(
      'Select a conversation to start chatting.',
    );
    expect(root.querySelector('.composer')).toBeNull();
    expect(root.querySelector('.conversation-item')).toBeNull();

    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('selects a conversation by navigating with the room query param without connecting when no room is set', async () => {
    await setup();
    flushConversations([conversation()]);

    let items = conversationItems();
    expect(items).toHaveLength(1);
    expect(normalizedText(items[0])).toContain('SH0042');
    expect(normalizedText(items[0])).toContain('Sipho Ndlovu');
    expect(normalizedText(items[0])).toContain('On my way');
    expect(items[0].classList.contains('active')).toBe(false);

    items[0].click();
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledWith(['/chat'], { queryParams: { room: ROOM_ID } });
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);

    items = conversationItems();
    expect(items).toHaveLength(1);
  });

  it('renders conversation preview, time, online dot and active highlight for the room query', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([
      conversation(),
      conversation({
        roomId: 'o43a1d4',
        orderId: 43,
        orderCode: 'SH0043',
        counterpart: { userId: 3, name: 'Lerato Mokoena', role: 'driver' },
        lastMessagePreview: null,
        lastMessageAt: null,
      }),
    ]);
    presenceStore.applyPresence('ONLINE', '3');
    fixture.detectChanges();

    const items = conversationItems();
    expect(items).toHaveLength(2);
    expect(normalizedText(items[0])).toContain('SH0042 · Sipho Ndlovu');
    expect(normalizedText(items[0])).toContain('On my way');
    expect(normalizedText(items[0])).toContain(
      formatLocalTime('2026-12-18T14:03:22.123Z'),
    );
    expect(items[0].classList.contains('active')).toBe(true);
    expect(items[0].getAttribute('aria-current')).toBe('true');
    expect(items[0].querySelector('.online-dot')).toBeNull();

    expect(normalizedText(items[1])).toContain('SH0043 · Lerato Mokoena');
    expect(normalizedText(items[1])).toContain('No messages yet');
    expect(items[1].classList.contains('active')).toBe(false);
    expect(items[1].querySelector('.online-dot')).not.toBeNull();

    ticketRequest().flush({ ticket: 'ticket-1', roomId: ROOM_ID, expiresInSeconds: 30 });
  });

  it('connects to the room query param, sends the ticket request and shows header metadata plus online dot', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);

    const request = ticketRequest();
    expect(request.request.body).toEqual({ roomId: ROOM_ID });
    expect(request.request.headers.get('Authorization')).toBe(
      `Bearer ${localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)}`,
    );
    expect(root.querySelector('.thread-title strong')?.textContent?.trim()).toBe(
      'SH0042 · Sipho Ndlovu',
    );
    expect(stateText()).toBe('connecting');
    expect(root.querySelector('.thread-header .online-dot')).toBeNull();
    expect(normalizedText(root)).not.toContain('Room o42a1d3');
    expect(normalizedText(root)).not.toContain('User 2');

    request.flush({ ticket: 'ticket-1', roomId: ROOM_ID, expiresInSeconds: 30 });
    fixture.detectChanges();

    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(FakeWebSocket.instances[0].url).toBe(`${WS_BASE}/chat?room=o42a1d3&ticket=ticket-1`);
    FakeWebSocket.instances[0].simulateOpen();
    fixture.detectChanges();
    expect(stateText()).toBe('connected');

    presenceStore.applyPresence('ONLINE', '2');
    fixture.detectChanges();
    expect(root.querySelector('.thread-header .online-dot')).not.toBeNull();
    expect(root.querySelector('.thread-title .online-dot')?.getAttribute('aria-label')).toBe(
      'Online',
    );

    expect(messageInput().getAttribute('aria-label')).toBe('Message');
    expect(root.querySelector('.thread-messages')?.getAttribute('aria-live')).toBe('polite');
    expect(sendButton().getAttribute('aria-label')).toBe('Send message');
    expect(sendButton().disabled).toBe(true);
  });

  it('shows the Conversation header fallback until conversation metadata arrives', async () => {
    await setup({ room: ROOM_ID });

    expect(root.querySelector('.thread-title strong')?.textContent?.trim()).toBe('Conversation');
    expect(stateText()).toBe('connecting');

    flushConversations([conversation()]);

    expect(root.querySelector('.thread-title strong')?.textContent?.trim()).toBe(
      'SH0042 · Sipho Ndlovu',
    );
    httpMock.expectNone(CONVERSATIONS_URL);

    ticketRequest().flush({ ticket: 'ticket-1', roomId: ROOM_ID, expiresInSeconds: 30 });
  });

  it.each(['bad room!', 'a/b', 'A'.repeat(65)])(
    'shows the room error without connecting for invalid room %j',
    async (room) => {
      await setup({ room });
      flushConversations();

      httpMock.expectNone(TICKETS_URL);
      expect(FakeWebSocket.instances).toHaveLength(0);
      expect(stateText()).toBe('error');
      expect(errorTexts()).toContain('Invalid or missing room.');
      expect(sendButton().disabled).toBe(true);
    },
  );

  it.each([403, 404])(
    'shows the room unavailable error on ticket %i without reconnecting',
    async (status) => {
      await setup({ room: ROOM_ID });
      flushConversations([conversation()]);
      vi.useFakeTimers();

      ticketRequest().flush(
        { title: status === 403 ? 'Forbidden' : 'Not Found', status, detail: 'Access denied' },
        { status, statusText: status === 403 ? 'Forbidden' : 'Not Found' },
      );
      fixture.detectChanges();

      expect(stateText()).toBe('error');
      expect(errorTexts()).toContain('Chat room is no longer available');
      expect(sendButton().disabled).toBe(true);
      vi.advanceTimersByTime(60_000);
      httpMock.expectNone(TICKETS_URL);
      expect(FakeWebSocket.instances).toHaveLength(0);
    },
  );

  it('renders history and live messages deduped by id, ordered by sentAt, with outgoing bubbles for the current user', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    const older = chatMessage({
      id: 'm1',
      senderId: '2',
      content: 'First',
      sentAt: '2026-12-18T14:03:00.000Z',
    });
    const newer = chatMessage({
      id: 'm2',
      senderId: '1',
      content: 'Second',
      sentAt: '2026-12-18T14:05:00.000Z',
    });

    socket.simulateMessage({ type: 'HISTORY', messages: [newer, older, { ...older }] });
    fixture.detectChanges();

    let items = messageElements();
    expect(items).toHaveLength(2);
    expect(normalizedText(items[0])).toContain('First');
    expect(normalizedText(items[0])).toContain(formatLocalTime(older.sentAt));
    expect(items[0].classList.contains('incoming')).toBe(true);
    expect(items[0].classList.contains('outgoing')).toBe(false);
    expect(normalizedText(items[1])).toContain('Second');
    expect(normalizedText(items[1])).toContain(formatLocalTime(newer.sentAt));
    expect(items[1].classList.contains('outgoing')).toBe(true);
    expect(items[1].classList.contains('incoming')).toBe(false);

    socket.simulateMessage({ type: 'MESSAGE', message: { ...newer } });
    fixture.detectChanges();
    expect(messageElements()).toHaveLength(2);

    const middle = chatMessage({
      id: 'm3',
      senderId: '2',
      content: 'Middle',
      sentAt: '2026-12-18T14:04:00.000Z',
    });
    socket.simulateMessage({ type: 'MESSAGE', message: middle });
    fixture.detectChanges();

    items = messageElements();
    expect(items.map((item) => normalizedText(item.querySelector('.message-bubble')))).toEqual([
      'First',
      'Middle',
      'Second',
    ]);

    socket.simulateMessage({
      type: 'MESSAGE',
      message: chatMessage({
        id: 'm4',
        senderId: '2',
        content: '<img src=x onerror=alert(1)>',
        sentAt: '2026-12-18T14:06:00.000Z',
      }),
    });
    fixture.detectChanges();
    const unsafe = messageElements()[3];
    expect(unsafe.querySelector('img')).toBeNull();
    expect(unsafe.querySelector('.message-bubble')?.textContent).toBe(
      '<img src=x onerror=alert(1)>',
    );
  });

  it('tie-breaks messages with the same sentAt by id', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    const sentAt = '2026-12-18T14:03:00.000Z';

    socket.simulateMessage({
      type: 'HISTORY',
      messages: [
        chatMessage({ id: 'b', content: 'B', sentAt }),
        chatMessage({ id: 'a', content: 'A', sentAt }),
      ],
    });
    fixture.detectChanges();

    expect(
      messageElements().map((item) => normalizedText(item.querySelector('.message-bubble'))),
    ).toEqual(['A', 'B']);
  });

  it('scrolls to the newest message only when the user is near the bottom', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    const container = root.querySelector<HTMLElement>('.thread-messages') as HTMLElement;
    let scrollHeight = 500;
    let scrollTop = 300;
    Object.defineProperty(container, 'scrollHeight', {
      configurable: true,
      get: () => scrollHeight,
    });
    Object.defineProperty(container, 'clientHeight', { configurable: true, value: 200 });
    Object.defineProperty(container, 'scrollTop', {
      configurable: true,
      get: () => scrollTop,
      set: (value: number) => {
        scrollTop = value;
      },
    });

    socket.simulateMessage({
      type: 'MESSAGE',
      message: chatMessage({ id: 'm1', sentAt: '2026-12-18T14:03:00.000Z' }),
    });
    scrollHeight = 540;
    fixture.detectChanges();
    expect(container.scrollTop).toBe(540);

    scrollTop = 0;
    socket.simulateMessage({
      type: 'MESSAGE',
      message: chatMessage({ id: 'm2', sentAt: '2026-12-18T14:04:00.000Z' }),
    });
    scrollHeight = 580;
    fixture.detectChanges();
    expect(container.scrollTop).toBe(0);
  });

  it('disables sending while disconnected or blank and keeps typed text across disconnects', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    expect(sendButton().disabled).toBe(true);
    typeMessage('hello');
    expect(sendButton().disabled).toBe(true);

    const socket = connect();
    expect(sendButton().disabled).toBe(false);
    typeMessage('   ');
    expect(sendButton().disabled).toBe(true);
    typeMessage('hello');
    expect(sendButton().disabled).toBe(false);

    socket.simulateClose(1000);
    fixture.detectChanges();
    expect(stateText()).toBe('offline');
    expect(sendButton().disabled).toBe(true);
    expect(messageInput().value).toBe('hello');

    const event = submitComposer();
    expect(event.defaultPrevented).toBe(true);
    expect(socket.sent).toEqual([]);
  });

  it('sends a trimmed MESSAGE frame, clears the input, and waits for the server echo before rendering', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    typeMessage('  Hello team  ');

    const event = submitComposer();
    expect(event.defaultPrevented).toBe(true);
    expect(socket.sent).toEqual([JSON.stringify({ type: 'MESSAGE', content: 'Hello team' })]);
    expect(messageInput().value).toBe('');
    expect(messageElements()).toHaveLength(0);

    socket.simulateMessage({
      type: 'MESSAGE',
      message: chatMessage({ id: 'echo-1', senderId: '1', content: 'Hello team' }),
    });
    fixture.detectChanges();

    expect(messageElements()).toHaveLength(1);
    expect(messageElements()[0].classList.contains('outgoing')).toBe(true);
    expect(normalizedText(messageElements()[0])).toContain('Hello team');
  });

  it('keeps the typed text and shows an error when sending fails', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    typeMessage('retry me');
    const sendSpy = vi.spyOn(socket, 'send').mockImplementation(() => {
      throw new Error('socket closed');
    });

    submitComposer();

    expect(messageInput().value).toBe('retry me');
    expect(errorTexts()).toContain('Message could not be sent');
    expect(messageElements()).toHaveLength(0);
    sendSpy.mockRestore();
  });

  it('does not send content longer than 2000 characters and shows the 4003 error text', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    const tooLong = 'a'.repeat(2001);
    typeMessage(tooLong);
    expect(sendButton().disabled).toBe(false);

    submitComposer();

    expect(socket.sent).toEqual([]);
    expect(errorTexts()).toContain('Message exceeds 2000 characters');
    expect(messageInput().value).toBe(tooLong);
  });

  it('updates online dots in the list and header from room ONLINE_USERS and PRESENCE frames', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    expect(root.querySelector('.conversation-item .online-dot')).toBeNull();
    expect(root.querySelector('.thread-header .online-dot')).toBeNull();

    socket.simulateMessage({ type: 'ONLINE_USERS', userIds: ['1', '2'] });
    fixture.detectChanges();
    expect(presenceStore.isOnline(2)).toBe(true);
    expect(root.querySelector('.conversation-item .online-dot')).not.toBeNull();
    expect(root.querySelector('.thread-header .online-dot')).not.toBeNull();

    socket.simulateMessage({ type: 'PRESENCE', event: 'OFFLINE', userId: '2' });
    fixture.detectChanges();
    expect(presenceStore.isOnline(2)).toBe(false);
    expect(root.querySelector('.conversation-item .online-dot')).toBeNull();
    expect(root.querySelector('.thread-header .online-dot')).toBeNull();

    socket.simulateMessage({ type: 'PRESENCE', event: 'ONLINE', userId: '2' });
    fixture.detectChanges();
    expect(presenceStore.isOnline(2)).toBe(true);
    expect(root.querySelector('.thread-header .online-dot')).not.toBeNull();

    socket.simulateMessage({ type: 'ONLINE_USERS', userIds: ['1'] });
    fixture.detectChanges();
    expect(presenceStore.isOnline(2)).toBe(false);
    expect(root.querySelector('.thread-header .online-dot')).toBeNull();
  });

  it('shows ERROR 4004 near the composer, restores rejected text, and keeps the connection open', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    typeMessage('important');
    submitComposer();
    expect(messageInput().value).toBe('');

    socket.simulateMessage({
      type: 'ERROR',
      code: '4004',
      message: 'Chat room is no longer available',
    });
    fixture.detectChanges();

    expect(errorTexts()).toContain('Chat room is no longer available');
    expect(messageInput().value).toBe('important');
    expect(stateText()).toBe('connected');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('shows server errors near the composer, restores rejected text, and keeps the connection open', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    typeMessage('important');
    submitComposer();

    socket.simulateMessage({
      type: 'ERROR',
      code: '5000',
      message: 'Message could not be sent',
    });
    fixture.detectChanges();

    expect(errorTexts()).toContain('Message could not be sent');
    expect(messageInput().value).toBe('important');
    expect(stateText()).toBe('connected');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('shows the room error and stops reconnecting when the server closes with 4002', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    vi.useFakeTimers();

    socket.simulateClose(4002);
    fixture.detectChanges();

    expect(stateText()).toBe('error');
    expect(errorTexts()).toContain('Invalid or missing room.');
    expect(sendButton().disabled).toBe(true);
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it('logs out and routes to /login when the server closes with 4001', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    const logoutSpy = vi.spyOn(auth, 'logout');

    socket.simulateClose(4001);
    fixture.detectChanges();

    expect(logoutSpy).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(stateText()).toBe('offline');
    expect(sendButton().disabled).toBe(true);
  });

  it('shows reconnecting after a retryable close', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    vi.useFakeTimers();

    socket.simulateClose(1011);
    fixture.detectChanges();
    expect(stateText()).toBe('reconnecting');
  });

  it('resets messages and reconnects when the room query changes', async () => {
    const params = new BehaviorSubject<ParamMap>(convertToParamMap({ room: ROOM_ID }));
    await setup({ queryParamMap: params });
    flushConversations([
      conversation(),
      conversation({
        roomId: 'o43a1d4',
        orderId: 43,
        orderCode: 'SH0043',
        counterpart: { userId: 3, name: 'Lerato Mokoena', role: 'driver' },
      }),
    ]);
    const firstSocket = connect(ROOM_ID);
    firstSocket.simulateMessage({
      type: 'HISTORY',
      messages: [chatMessage({ id: 'm1', content: 'Room one message' })],
    });
    fixture.detectChanges();
    expect(messageElements()).toHaveLength(1);

    params.next(convertToParamMap({ room: 'o43a1d4' }));
    fixture.detectChanges();

    expect(firstSocket.closeCodes).toEqual([1000]);
    const request = ticketRequest();
    expect(request.request.body).toEqual({ roomId: 'o43a1d4' });
    request.flush({ ticket: 'ticket-2', roomId: 'o43a1d4', expiresInSeconds: 30 });
    fixture.detectChanges();

    expect(FakeWebSocket.instances).toHaveLength(2);
    expect(FakeWebSocket.instances[1].url).toBe(
      `${WS_BASE}/chat?room=o43a1d4&ticket=ticket-2`,
    );
    expect(messageElements()).toHaveLength(0);
    expect(root.querySelector('.thread-title strong')?.textContent?.trim()).toBe(
      'SH0043 · Lerato Mokoena',
    );
    expect(stateText()).toBe('connecting');
    httpMock.expectNone(CONVERSATIONS_URL);

    params.next(convertToParamMap({}));
    fixture.detectChanges();

    expect(FakeWebSocket.instances[1].closeCodes).toEqual([1000]);
    expect(root.querySelector('.thread-panel.no-room')).not.toBeNull();
    expect(normalizedText(root.querySelector('.thread-panel.no-room'))).toBe(
      'Select a conversation to start chatting.',
    );
    httpMock.expectNone(TICKETS_URL);
  });

  it('closes the open socket with code 1000 and clears pending timers when destroyed', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();

    fixture.destroy();

    expect(socket.closeCodes).toEqual([1000]);
  });

  it('clears a pending reconnect timer when destroyed', async () => {
    await setup({ room: ROOM_ID });
    flushConversations([conversation()]);
    const socket = connect();
    vi.useFakeTimers();

    socket.simulateClose(1011);
    fixture.detectChanges();
    expect(stateText()).toBe('reconnecting');

    fixture.destroy();
    vi.advanceTimersByTime(60_000);
    httpMock.expectNone(TICKETS_URL);
  });
});
