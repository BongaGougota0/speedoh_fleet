import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from '../../core/auth/auth.models';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { AuthService } from '../../core/auth/auth.service';
import { ChatMessage } from '../../core/chat/chat.models';
import { FakeWebSocket } from '../../core/chat/testing/fake-websocket';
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
const WS_BASE = environment.apiBaseUrl.replace(/^http/, 'ws');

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
    roomId: 'general',
    senderId: '2',
    content: 'Hello',
    sentAt: '2026-12-18T14:03:22.123Z',
    ...overrides,
  };
}

function formatLocalTime(iso: string): string {
  const date = new Date(iso);
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
}

function activatedRouteWithRoom(room: string | undefined): Partial<ActivatedRoute> {
  const queryParamMap = convertToParamMap(room === undefined ? {} : { room });
  return {
    queryParamMap: of(queryParamMap),
    snapshot: { queryParamMap } as unknown as ActivatedRoute['snapshot'],
  };
}

interface SetupOptions {
  room?: string;
  token?: string | null;
}

describe('Chat', () => {
  let fixture: ComponentFixture<Chat>;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let auth: AuthService;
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

    await TestBed.configureTestingModule({
      imports: [Chat],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: activatedRouteWithRoom(options.room) },
      ],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(Chat);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  };

  const ticketRequest = () =>
    httpMock.expectOne((request) => request.method === 'POST' && request.url === TICKETS_URL);

  const connect = (room = 'general', ticket = 'ticket-1'): FakeWebSocket => {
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

  const onlineItems = (): HTMLElement[] =>
    Array.from(root.querySelectorAll<HTMLElement>('.conversation-item'));

  it('renders inside the dashboard shell with Orders active and keeps the chat layout and a11y hooks', async () => {
    await setup();

    const details = Array.from(root.querySelectorAll<HTMLDetailsElement>('details'));
    expect(details).toHaveLength(2);
    expect(details[0].open).toBe(false);
    expect(details[1].open).toBe(true);
    const ordersLink = Array.from(root.querySelectorAll<HTMLAnchorElement>('.submenu a')).find(
      (link) => link.textContent?.trim() === 'Orders',
    );
    expect(ordersLink?.classList.contains('active')).toBe(true);
    expect(ordersLink?.getAttribute('aria-current')).toBe('page');
    expect(root.querySelector('.toolbar h2')?.textContent?.trim()).toBe('Chat');

    expect(root.querySelector('.card.chat-shell')).not.toBeNull();
    expect(root.querySelector('.conversation-panel')).not.toBeNull();
    expect(root.querySelector('.thread-panel')).not.toBeNull();
    expect(root.querySelector('.composer')).not.toBeNull();
    expect(normalizedText(root.querySelector('.panel-heading'))).toContain('Room');
    expect(normalizedText(root.querySelector('.panel-heading'))).toContain('general');
    expect(normalizedText(root.querySelector('.thread-header'))).toContain('Room general');
    expect(stateText()).toBe('connecting');
    expect(normalizedText(root)).not.toContain('Naledi Khumalo');
    expect(normalizedText(root)).not.toContain('James Naidoo');

    expect(messageInput().getAttribute('aria-label')).toBe('Message');
    expect(messageInput().disabled).toBe(false);
    expect(root.querySelector('.thread-messages')?.getAttribute('aria-live')).toBe('polite');
    expect(sendButton().getAttribute('aria-label')).toBe('Send message');
    expect(sendButton().disabled).toBe(true);

    const request = ticketRequest();
    expect(request.request.body).toEqual({ roomId: 'general' });
    expect(request.request.headers.get('Authorization')).toBe(
      `Bearer ${localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)}`,
    );
    request.flush({ ticket: 'ticket-1', roomId: 'general', expiresInSeconds: 30 });
    fixture.detectChanges();

    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(FakeWebSocket.instances[0].url).toBe(`${WS_BASE}/chat?room=general&ticket=ticket-1`);
    FakeWebSocket.instances[0].simulateOpen();
    fixture.detectChanges();
    expect(stateText()).toBe('connected');
  });

  it('connects to the room from the route query parameter', async () => {
    await setup({ room: 'dispatch_1' });

    const request = ticketRequest();
    expect(request.request.body).toEqual({ roomId: 'dispatch_1' });
    request.flush({ ticket: 'ticket-x', roomId: 'dispatch_1', expiresInSeconds: 30 });
    fixture.detectChanges();

    expect(FakeWebSocket.instances[0].url).toBe(`${WS_BASE}/chat?room=dispatch_1&ticket=ticket-x`);
    expect(normalizedText(root.querySelector('.panel-heading'))).toContain('dispatch_1');
    expect(normalizedText(root.querySelector('.thread-header'))).toContain('Room dispatch_1');
  });

  it.each(['bad room!', 'a/b', 'A'.repeat(65)])(
    'shows the room error without connecting for invalid room %j',
    async (room) => {
      await setup({ room });

      httpMock.expectNone(TICKETS_URL);
      expect(FakeWebSocket.instances).toHaveLength(0);
      expect(stateText()).toBe('error');
      expect(errorTexts()).toContain('Invalid or missing room.');
      expect(sendButton().disabled).toBe(true);
    },
  );

  it('renders history and live messages deduped by id, ordered by sentAt, with outgoing bubbles for the current user', async () => {
    await setup();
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
    await setup();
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
    await setup();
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
    await setup();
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
    await setup();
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
    await setup();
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
    await setup();
    const socket = connect();
    const tooLong = 'a'.repeat(2001);
    typeMessage(tooLong);
    expect(sendButton().disabled).toBe(false);

    submitComposer();

    expect(socket.sent).toEqual([]);
    expect(errorTexts()).toContain('Message exceeds 2000 characters');
    expect(messageInput().value).toBe(tooLong);
  });

  it('updates the online users list from ONLINE_USERS and PRESENCE frames', async () => {
    await setup();
    const socket = connect();

    socket.simulateMessage({ type: 'ONLINE_USERS', userIds: ['2', '1'] });
    fixture.detectChanges();
    let items = onlineItems();
    expect(items).toHaveLength(2);
    expect(normalizedText(items[0])).toContain('User 1');
    expect(normalizedText(items[0])).toContain('You');
    expect(normalizedText(items[1])).toContain('User 2');
    expect(normalizedText(items[1])).toContain('Online');

    socket.simulateMessage({ type: 'PRESENCE', event: 'ONLINE', userId: '3' });
    socket.simulateMessage({ type: 'PRESENCE', event: 'ONLINE', userId: '2' });
    fixture.detectChanges();
    items = onlineItems();
    expect(items).toHaveLength(3);
    expect(normalizedText(root.querySelector('.conversation-list'))).toContain('User 3');

    socket.simulateMessage({ type: 'PRESENCE', event: 'OFFLINE', userId: '2' });
    fixture.detectChanges();
    items = onlineItems();
    expect(items).toHaveLength(2);
    expect(normalizedText(root.querySelector('.conversation-list'))).not.toContain('User 2');

    socket.simulateMessage({ type: 'PRESENCE', event: 'OFFLINE', userId: '99' });
    fixture.detectChanges();
    expect(onlineItems()).toHaveLength(2);
  });

  it('shows ERROR frames near the composer, restores rejected text, and keeps the connection open', async () => {
    await setup();
    const socket = connect();
    typeMessage('important');
    submitComposer();
    expect(messageInput().value).toBe('');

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
    await setup();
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
    await setup();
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
    await setup();
    const socket = connect();
    vi.useFakeTimers();

    socket.simulateClose(1011);
    fixture.detectChanges();
    expect(stateText()).toBe('reconnecting');
  });

  it('closes the open socket with code 1000 and clears pending timers when destroyed', async () => {
    await setup();
    const socket = connect();

    fixture.destroy();

    expect(socket.closeCodes).toEqual([1000]);
  });

  it('clears a pending reconnect timer when destroyed', async () => {
    await setup();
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
