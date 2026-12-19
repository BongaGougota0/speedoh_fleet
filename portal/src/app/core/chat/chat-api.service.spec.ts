import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { environment } from '../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from '../auth/auth.models';
import { authInterceptor } from '../auth/auth.interceptor';
import { ChatApiService } from './chat-api.service';
import { ChatRoomResponse, ConversationResponse } from './chat.models';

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
const ROOMS_URL = `${environment.apiBaseUrl}/api/chat/rooms`;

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

function room(overrides: Partial<ChatRoomResponse> = {}): ChatRoomResponse {
  return {
    roomId: 'o42a1d3',
    orderId: 42,
    orderCode: 'SH0042',
    counterpart: { userId: 1, name: 'Anele Dlamini', role: 'admin' },
    counterpartOnline: true,
    createdAt: '2026-12-18T09:00:00.000Z',
    ...overrides,
  };
}

describe('ChatApiService', () => {
  let service: ChatApiService;
  let httpMock: HttpTestingController;
  let token: string;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    token = makeToken();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    await TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    service = TestBed.inject(ChatApiService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  it('loads conversations from GET /api/chat/conversations with the auth header', () => {
    const list = [conversation()];
    let received: ConversationResponse[] | undefined;
    service.getConversations().subscribe((value) => {
      received = value;
    });

    const request = httpMock.expectOne(
      (candidate) => candidate.method === 'GET' && candidate.url === CONVERSATIONS_URL,
    );
    expect(request.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    request.flush(list);

    expect(received).toEqual(list);
  });

  it('creates a room with POST /api/chat/rooms and the orderId body', () => {
    const response = room();
    let received: ChatRoomResponse | undefined;
    service.createRoom(42).subscribe((value) => {
      received = value;
    });

    const request = httpMock.expectOne(
      (candidate) => candidate.method === 'POST' && candidate.url === ROOMS_URL,
    );
    expect(request.request.body).toEqual({ orderId: 42 });
    expect(request.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    request.flush(response);

    expect(received).toEqual(response);
  });
});
