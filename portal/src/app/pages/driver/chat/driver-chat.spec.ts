import { Component } from '@angular/core';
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
import { environment } from '../../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from '../../../core/auth/auth.models';
import { AuthService } from '../../../core/auth/auth.service';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import { HEARTBEAT_INTERVAL_MS } from '../../../core/chat/chat-socket.service';
import {
  CHAT_CONTENT_TOO_LONG_MESSAGE,
  ChatMessage,
  ConversationResponse,
  TicketResponse,
} from '../../../core/chat/chat.models';
import { PresenceStore } from '../../../core/presence/presence.store';
import { PortalShell } from '../../../shared/portal-shell/portal-shell';
import { DriverChat, ROOM_ERROR_MESSAGE } from './driver-chat';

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

  emitMessage(raw: string): void {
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

function chatMessage(
  id: string,
  senderId: string,
  content: string,
  sentAt: string,
  roomId = ROOM_ID,
): ChatMessage {
  return { id, roomId, senderId, content, sentAt };
}

function expectedLocalTime(sentAt: string): string {
  const date = new Date(sentAt);
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`;
}

function normalizedText(element: Element | null | undefined): string {
  return (element?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

@Component({
  selector: 'app-driver-chat-host',
  imports: [PortalShell, DriverChat],
  template: `
    <app-portal-shell role="driver" active="driver-chat">
      <app-driver-chat></app-driver-chat>
    </app-portal-shell>
  `,
})
class DriverChatHost {}

interface ChatContext {
  fixture: ComponentFixture<DriverChatHost>;
  root: HTMLElement;
  httpMock: HttpTestingController;
  navigate: ReturnType<typeof vi.spyOn>;
  queryParams: BehaviorSubject<ParamMap>;
  presenceStore: PresenceStore;
}

describe('DriverChat', () => {
  let activeFixture: ComponentFixture<DriverChatHost> | null = null;
  let activeHttpMock: HttpTestingController | null = null;
  let seededToken = '';

  beforeEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    FakeWebSocket.instances = [];
    vi.stubGlobal('WebSocket', FakeWebSocket);
    seededToken = makeToken();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, seededToken);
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
    queryParams: Record<string, string> = { room: ROOM_ID },
    options: { conversations?: ConversationResponse[]; flushConversations?: boolean } = {},
  ): Promise<ChatContext> {
    const queryParams$ = new BehaviorSubject<ParamMap>(convertToParamMap(queryParams));
    await TestBed.configureTestingModule({
      imports: [DriverChatHost],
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
    const fixture = TestBed.createComponent(DriverChatHost);
    fixture.detectChanges();
    if (options.flushConversations !== false) {
      httpMock
        .expectOne((request) => request.method === 'GET' && request.url === CONVERSATIONS_URL)
        .flush(options.conversations ?? []);
      fixture.detectChanges();
    }
    await fixture.whenStable();
    activeFixture = fixture;
    activeHttpMock = httpMock;
    const root = fixture.nativeElement as HTMLElement;
    return {
      fixture,
      root,
      httpMock,
      navigate,
      queryParams: queryParams$,
      presenceStore: TestBed.inject(PresenceStore),
    };
  }

  function expectTicketRequest(httpMock: HttpTestingController): TestRequest {
    return httpMock.expectOne(
      (request) => request.method === 'POST' && request.url === TICKETS_URL,
    );
  }

  function openChat(ctx: ChatContext, roomId = ROOM_ID, ticketValue = 'ticket-1'): FakeWebSocket {
    const request = expectTicketRequest(ctx.httpMock);
    expect(request.request.body).toEqual({ roomId });
    request.flush({
      ticket: ticketValue,
      roomId,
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

  function typeMessage(root: HTMLElement, value: string): HTMLInputElement {
    const input = root.querySelector<HTMLInputElement>('.composer input');
    if (!input) throw new Error('Composer input not found');
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    return input;
  }

  function submitComposer(root: HTMLElement): void {
    const form = root.querySelector<HTMLFormElement>('.composer');
    if (!form) throw new Error('Composer form not found');
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
  }

  const sendButton = (root: HTMLElement): HTMLButtonElement => {
    const button = root.querySelector<HTMLButtonElement>('.composer button');
    if (!button) throw new Error('Send button not found');
    return button;
  };

  it('renders inside the driver portal shell with Chat active', async () => {
    const ctx = await createChat({});

    expect(ctx.root.querySelector('.sidebar .brand')?.textContent).toContain('Speedoh Driver');
    const chatLink = ctx.root.querySelector<HTMLAnchorElement>('.menu a[href="/driver/chat"]');
    const deliveriesLink = ctx.root.querySelector<HTMLAnchorElement>(
      '.menu a[href="/driver/deliveries"]',
    );
    expect(chatLink?.classList.contains('active')).toBe(true);
    expect(chatLink?.getAttribute('aria-current')).toBe('page');
    expect(deliveriesLink?.classList.contains('active')).toBe(false);
    expect(deliveriesLink?.getAttribute('aria-current')).toBeNull();
    expect(ctx.root.querySelector('.toolbar h2')?.textContent?.trim()).toBe('Chat');
  });

  it('shows the conversation panel and no-room prompt without requesting a ticket or socket', async () => {
    const ctx = await createChat({});

    expect(normalizedText(ctx.root.querySelector('.conversation-empty'))).toBe(
      'No conversations yet.',
    );
    expect(normalizedText(ctx.root.querySelector('.thread-empty'))).toContain(
      'Select a conversation to start chatting.',
    );
    expect(ctx.root.querySelector('.thread-header')).toBeNull();
    expect(ctx.root.querySelector('.composer')).toBeNull();
    ctx.httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(0);
  });

  it('requests a ticket for the room query parameter with existing auth and shows connection state', async () => {
    const ctx = await createChat({ room: ROOM_ID });

    expect(normalizedText(ctx.root.querySelector('.thread-title strong'))).toBe('Conversation');
    expect(normalizedText(ctx.root.querySelector('.conversation-panel-header span'))).toBe(
      'Conversations',
    );
    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('connecting');
    expect(ctx.root.querySelector('.thread-messages')?.getAttribute('aria-live')).toBe('polite');
    expect(
      ctx.root.querySelector<HTMLInputElement>('.composer input')?.getAttribute('aria-label'),
    ).toBe('Message');
    expect(sendButton(ctx.root).getAttribute('aria-label')).toBe('Send message');
    expect(sendButton(ctx.root).disabled).toBe(true);
    expect(ctx.root.querySelector('.conversation-empty')?.textContent).toContain(
      'No conversations yet.',
    );

    const request = expectTicketRequest(ctx.httpMock);
    expect(request.request.body).toEqual({ roomId: ROOM_ID });
    expect(request.request.headers.get('Authorization')).toBe(`Bearer ${seededToken}`);
    request.flush({ ticket: 'ticket-1', roomId: ROOM_ID, expiresInSeconds: 30 });

    expect(FakeWebSocket.instances).toHaveLength(1);
    const socket = FakeWebSocket.last();
    expect(socket.url).toBe(`${WS_BASE}/chat?room=${ROOM_ID}&ticket=ticket-1`);
    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('connecting');

    socket.emitOpen();
    ctx.fixture.detectChanges();
    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('connected');
  });

  it('uses a valid room query parameter for the ticket and socket URL', async () => {
    const roomId = 'o43a2d7';
    const ctx = await createChat({ room: roomId });

    expect(normalizedText(ctx.root.querySelector('.thread-title strong'))).toBe('Conversation');
    const request = expectTicketRequest(ctx.httpMock);
    expect(request.request.body).toEqual({ roomId });
    request.flush({ ticket: 'ticket-room', roomId, expiresInSeconds: 30 });
    expect(FakeWebSocket.last().url).toBe(`${WS_BASE}/chat?room=${roomId}&ticket=ticket-room`);
  });

  it('resets messages and reconnects when the room query changes', async () => {
    const ctx = await createChat({ room: ROOM_ID });
    const firstSocket = openChat(ctx, ROOM_ID);
    pushFrame(ctx, firstSocket, {
      type: 'HISTORY',
      messages: [chatMessage('m1', '9', 'Old room', '2026-12-18T10:00:00.000Z')],
    });
    expect(ctx.root.querySelectorAll('.message')).toHaveLength(1);

    const nextRoom = 'o43a2d7';
    ctx.queryParams.next(convertToParamMap({ room: nextRoom }));
    ctx.fixture.detectChanges();

    expect(firstSocket.close).toHaveBeenCalledWith(1_000);
    expect(ctx.root.querySelectorAll('.message')).toHaveLength(0);
    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('connecting');
    const request = expectTicketRequest(ctx.httpMock);
    expect(request.request.body).toEqual({ roomId: nextRoom });
    request.flush({ ticket: 'ticket-2', roomId: nextRoom, expiresInSeconds: 30 });
    expect(FakeWebSocket.last().url).toBe(`${WS_BASE}/chat?room=${nextRoom}&ticket=ticket-2`);
  });

  it.each(['bad room!', '', 'a'.repeat(65)])(
    'shows the room error without connecting for invalid room %j',
    async (room) => {
      const ctx = await createChat({ room });

      ctx.httpMock.expectNone(TICKETS_URL);
      expect(FakeWebSocket.instances).toHaveLength(0);
      expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('error');
      expect(normalizedText(ctx.root.querySelector('.composer-error'))).toContain(
        ROOM_ERROR_MESSAGE,
      );
      expect(sendButton(ctx.root).disabled).toBe(true);
      expect(ctx.navigate).not.toHaveBeenCalled();
    },
  );

  it.each([403, 404])(
    'shows the room error without reconnecting when the ticket request returns %i',
    async (status) => {
      const ctx = await createChat({ room: ROOM_ID });
      vi.useFakeTimers();
      expectTicketRequest(ctx.httpMock).flush(
        { title: status === 403 ? 'Forbidden' : 'Not Found', status, detail: 'Access denied' },
        { status, statusText: status === 403 ? 'Forbidden' : 'Not Found' },
      );
      ctx.fixture.detectChanges();

      expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('error');
      expect(normalizedText(ctx.root.querySelector('.composer-error'))).toContain(
        ROOM_ERROR_MESSAGE,
      );
      expect(sendButton(ctx.root).disabled).toBe(true);
      expect(ctx.navigate).not.toHaveBeenCalled();
      ctx.httpMock.expectNone(TICKETS_URL);
      vi.advanceTimersByTime(60_000);
      ctx.httpMock.expectNone(TICKETS_URL);
      expect(FakeWebSocket.instances).toHaveLength(0);
    },
  );

  it('renders history and live messages deduped by id, sorted by sentAt, and text-only', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);
    const first = chatMessage(
      'm1',
      '9',
      '<img src=x onerror="alert(1)">',
      '2026-12-18T10:01:00.000Z',
    );
    const second = chatMessage('m2', '7', 'Second', '2026-12-18T10:02:00.000Z');
    const third = chatMessage('m3', '7', 'Third', '2026-12-18T10:03:00.000Z');

    pushFrame(ctx, socket, { type: 'HISTORY', messages: [second, first, first] });
    pushFrame(ctx, socket, { type: 'MESSAGE', message: second });
    pushFrame(ctx, socket, { type: 'MESSAGE', message: third });

    const rows = Array.from(ctx.root.querySelectorAll('.message'));
    expect(rows).toHaveLength(3);
    expect(rows.map((row) => row.querySelector('.message-bubble')?.textContent)).toEqual([
      first.content,
      'Second',
      'Third',
    ]);
    expect(rows[0].classList.contains('incoming')).toBe(true);
    expect(rows[0].classList.contains('outgoing')).toBe(false);
    expect(rows[1].classList.contains('outgoing')).toBe(true);
    expect(rows[2].classList.contains('outgoing')).toBe(true);
    expect(ctx.root.querySelector('.thread-messages img')).toBeNull();
    const times = Array.from(ctx.root.querySelectorAll('.message-time')).map((element) =>
      normalizedText(element),
    );
    expect(times).toEqual([
      expectedLocalTime(first.sentAt),
      expectedLocalTime(second.sentAt),
      expectedLocalTime(third.sentAt),
    ]);
  });

  it('disables send while blank, connecting, or reconnecting and keeps typed text', async () => {
    const ctx = await createChat();
    expect(sendButton(ctx.root).disabled).toBe(true);

    const socket = openChat(ctx);
    expect(sendButton(ctx.root).disabled).toBe(true);

    const input = typeMessage(ctx.root, '   ');
    ctx.fixture.detectChanges();
    expect(sendButton(ctx.root).disabled).toBe(true);

    typeMessage(ctx.root, 'Hello');
    ctx.fixture.detectChanges();
    expect(sendButton(ctx.root).disabled).toBe(false);

    socket.emitClose(1006);
    ctx.fixture.detectChanges();
    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('reconnecting');
    expect(sendButton(ctx.root).disabled).toBe(true);
    expect(input.value).toBe('Hello');
  });

  it('sends a trimmed MESSAGE, clears the input, and waits for the server echo', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);

    typeMessage(ctx.root, '   ');
    submitComposer(ctx.root);
    ctx.fixture.detectChanges();
    expect(socket.send).not.toHaveBeenCalled();

    const input = typeMessage(ctx.root, '  Hello team  ');
    ctx.fixture.detectChanges();
    expect(sendButton(ctx.root).disabled).toBe(false);
    submitComposer(ctx.root);
    ctx.fixture.detectChanges();

    expect(socket.sentFrames()).toEqual([{ type: 'MESSAGE', content: 'Hello team' }]);
    expect(input.value).toBe('');
    expect(ctx.root.querySelectorAll('.message')).toHaveLength(0);
    expect(ctx.root.querySelector('.composer-error')).toBeNull();

    const echo = chatMessage('m1', '7', 'Hello team', '2026-12-18T10:00:00.000Z');
    pushFrame(ctx, socket, { type: 'MESSAGE', message: echo });
    const rows = ctx.root.querySelectorAll('.message');
    expect(rows).toHaveLength(1);
    expect(rows[0].classList.contains('outgoing')).toBe(true);
    expect(rows[0].querySelector('.message-bubble')?.textContent).toBe('Hello team');
  });

  it('keeps the typed text and shows an error when the socket send fails', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);
    const input = typeMessage(ctx.root, 'Draft message');
    ctx.fixture.detectChanges();
    socket.send.mockImplementationOnce(() => {
      throw new Error('send failed');
    });

    submitComposer(ctx.root);
    ctx.fixture.detectChanges();

    expect(input.value).toBe('Draft message');
    expect(normalizedText(ctx.root.querySelector('.composer-error'))).toBe(
      'Message could not be sent',
    );
    expect(ctx.root.querySelectorAll('.message')).toHaveLength(0);
    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('connected');
  });

  it('does not send content longer than 2000 characters and shows the contract error', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);
    const tooLong = 'a'.repeat(2001);
    const input = typeMessage(ctx.root, tooLong);
    ctx.fixture.detectChanges();

    submitComposer(ctx.root);
    ctx.fixture.detectChanges();

    expect(socket.send).not.toHaveBeenCalled();
    expect(input.value).toBe(tooLong);
    expect(normalizedText(ctx.root.querySelector('.composer-error'))).toBe(
      CHAT_CONTENT_TOO_LONG_MESSAGE,
    );
    expect(ctx.root.querySelectorAll('.message')).toHaveLength(0);
  });

  it('forwards ONLINE_USERS and PRESENCE frames to the presence store idempotently', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);
    expect(ctx.presenceStore.onlineUserIds()).toEqual([]);

    pushFrame(ctx, socket, { type: 'ONLINE_USERS', userIds: ['7', '9'] });
    expect(ctx.presenceStore.onlineUserIds()).toEqual(['7', '9']);

    pushFrame(ctx, socket, { type: 'PRESENCE', event: 'ONLINE', userId: '10' });
    pushFrame(ctx, socket, { type: 'PRESENCE', event: 'ONLINE', userId: '10' });
    expect(ctx.presenceStore.onlineUserIds()).toEqual(['7', '9', '10']);

    pushFrame(ctx, socket, { type: 'PRESENCE', event: 'OFFLINE', userId: '9' });
    pushFrame(ctx, socket, { type: 'PRESENCE', event: 'OFFLINE', userId: '9' });
    expect(ctx.presenceStore.onlineUserIds()).toEqual(['7', '10']);
  });

  it('shows ERROR frames near the composer without closing the connection', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);

    pushFrame(ctx, socket, { type: 'ERROR', code: '4000', message: 'Invalid message' });

    const error = ctx.root.querySelector('.composer-error');
    expect(normalizedText(error)).toBe('Invalid message');
    expect(error?.getAttribute('role')).toBe('alert');
    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('connected');
    expect(socket.close).not.toHaveBeenCalled();

    typeMessage(ctx.root, 'Retry');
    ctx.fixture.detectChanges();
    submitComposer(ctx.root);
    ctx.fixture.detectChanges();
    expect(socket.sentFrames()).toEqual([{ type: 'MESSAGE', content: 'Retry' }]);
    expect(ctx.root.querySelector('.composer-error')).toBeNull();
  });

  it('restores the last sent text when a server ERROR rejects it and the draft is empty', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);
    const input = typeMessage(ctx.root, '  Rejected text  ');
    ctx.fixture.detectChanges();
    submitComposer(ctx.root);
    ctx.fixture.detectChanges();

    expect(socket.sentFrames()).toEqual([{ type: 'MESSAGE', content: 'Rejected text' }]);
    expect(input.value).toBe('');

    pushFrame(ctx, socket, { type: 'ERROR', code: '5000', message: 'Message could not be sent' });

    expect(input.value).toBe('Rejected text');
    expect(normalizedText(ctx.root.querySelector('.composer-error'))).toBe(
      'Message could not be sent',
    );
    expect(sendButton(ctx.root).disabled).toBe(false);
    expect(ctx.root.querySelectorAll('.message')).toHaveLength(0);
  });

  it('shows ERROR 4004 near the composer, keeps the socket open, and restores the rejected draft', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);
    const input = typeMessage(ctx.root, '  Late message  ');
    ctx.fixture.detectChanges();
    submitComposer(ctx.root);
    ctx.fixture.detectChanges();
    expect(socket.sentFrames()).toEqual([{ type: 'MESSAGE', content: 'Late message' }]);

    pushFrame(ctx, socket, {
      type: 'ERROR',
      code: '4004',
      message: 'Chat room is no longer available',
    });

    expect(normalizedText(ctx.root.querySelector('.composer-error'))).toBe(
      'Chat room is no longer available',
    );
    expect(input.value).toBe('Late message');
    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('connected');
    expect(socket.close).not.toHaveBeenCalled();
  });

  it('clears last sent tracking on echo and never overwrites a non-empty draft on ERROR', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);

    typeMessage(ctx.root, 'Accepted');
    ctx.fixture.detectChanges();
    submitComposer(ctx.root);
    ctx.fixture.detectChanges();
    expect(socket.sentFrames()).toEqual([{ type: 'MESSAGE', content: 'Accepted' }]);
    expect(ctx.root.querySelector<HTMLInputElement>('.composer input')?.value).toBe('');
    pushFrame(ctx, socket, {
      type: 'MESSAGE',
      message: chatMessage('m1', '7', 'Accepted', '2026-12-18T10:00:00.000Z'),
    });
    expect(ctx.root.querySelectorAll('.message')).toHaveLength(1);
    pushFrame(ctx, socket, { type: 'ERROR', code: '5000', message: 'Server error' });
    expect(ctx.root.querySelector<HTMLInputElement>('.composer input')?.value).toBe('');
    expect(normalizedText(ctx.root.querySelector('.composer-error'))).toBe('Server error');

    typeMessage(ctx.root, 'Another message');
    ctx.fixture.detectChanges();
    submitComposer(ctx.root);
    ctx.fixture.detectChanges();
    const draft = typeMessage(ctx.root, 'Still typing');
    ctx.fixture.detectChanges();
    pushFrame(ctx, socket, { type: 'ERROR', code: '4000', message: 'Invalid message' });

    expect(draft.value).toBe('Still typing');
    expect(normalizedText(ctx.root.querySelector('.composer-error'))).toBe('Invalid message');
  });

  it('shows the room error on close code 4002 without reconnecting', async () => {
    const ctx = await createChat();
    vi.useFakeTimers();
    const socket = openChat(ctx);

    socket.emitClose(4002);
    ctx.fixture.detectChanges();

    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('error');
    expect(normalizedText(ctx.root.querySelector('.composer-error'))).toContain(ROOM_ERROR_MESSAGE);
    expect(sendButton(ctx.root).disabled).toBe(true);
    expect(ctx.navigate).not.toHaveBeenCalled();
    vi.advanceTimersByTime(60_000);
    ctx.httpMock.expectNone(TICKETS_URL);
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it('logs out and routes to login on close code 4001', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);

    socket.emitClose(4001);
    ctx.fixture.detectChanges();

    expect(TestBed.inject(AuthService).token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(ctx.navigate).toHaveBeenCalledWith(['/login']);
    expect(normalizedText(ctx.root.querySelector('.connection-state'))).toBe('offline');
  });

  it('scrolls to the newest message only when the user is near the bottom', async () => {
    const ctx = await createChat();
    const socket = openChat(ctx);
    const list = ctx.root.querySelector<HTMLElement>('.thread-messages');
    if (!list) throw new Error('Message list not found');

    let scrollHeight = 1_000;
    Object.defineProperty(list, 'scrollHeight', {
      configurable: true,
      get: () => scrollHeight,
    });
    Object.defineProperty(list, 'clientHeight', {
      configurable: true,
      get: () => 300,
    });
    list.scrollTop = 0;
    pushFrame(ctx, socket, {
      type: 'MESSAGE',
      message: chatMessage('m1', '9', 'First', '2026-12-18T10:00:00.000Z'),
    });
    expect(list.scrollTop).toBe(0);

    scrollHeight = 1_200;
    list.scrollTop = 900;
    pushFrame(ctx, socket, {
      type: 'MESSAGE',
      message: chatMessage('m2', '9', 'Second', '2026-12-18T10:01:00.000Z'),
    });
    await ctx.fixture.whenStable();
    expect(list.scrollTop).toBe(1_200);
  });

  it('closes the socket with 1000 and clears timers when the page is destroyed', async () => {
    const ctx = await createChat();
    vi.useFakeTimers();
    const socket = openChat(ctx);

    ctx.fixture.destroy();
    activeFixture = null;

    expect(socket.close).toHaveBeenCalledWith(1_000);
    vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS * 2);
    expect(socket.send).not.toHaveBeenCalled();
    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(ctx.httpMock.match(TICKETS_URL)).toHaveLength(0);
  });
});
