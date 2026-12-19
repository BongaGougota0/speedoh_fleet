import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { ChatApiService } from './chat-api.service';
import { ChatRoomResponse, ConversationResponse } from './chat.models';

const API = environment.apiBaseUrl;
const CONVERSATIONS_URL = `${API}/api/chat/conversations`;
const ROOMS_URL = `${API}/api/chat/rooms`;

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

function room(overrides: Partial<ChatRoomResponse> = {}): ChatRoomResponse {
  return {
    roomId: 'o42a1d3',
    orderId: 42,
    orderCode: 'SH0042',
    counterpart: { userId: 3, name: 'Sipho Ndlovu', role: 'driver' },
    counterpartOnline: true,
    createdAt: '2026-12-18T13:00:00Z',
    ...overrides,
  };
}

describe('ChatApiService', () => {
  let service: ChatApiService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(ChatApiService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('loads conversations with GET /api/chat/conversations', () => {
    const response = [conversation()];
    let result: ConversationResponse[] | undefined;
    service.getConversations().subscribe((value) => {
      result = value;
    });

    const request = httpMock.expectOne(
      (candidate) => candidate.method === 'GET' && candidate.url === CONVERSATIONS_URL,
    );
    request.flush(response);

    expect(result).toEqual(response);
  });

  it('creates a room with POST /api/chat/rooms and the orderId body', () => {
    const response = room();
    let result: ChatRoomResponse | undefined;
    service.createRoom(42).subscribe((value) => {
      result = value;
    });

    const request = httpMock.expectOne(
      (candidate) => candidate.method === 'POST' && candidate.url === ROOMS_URL,
    );
    expect(request.request.body).toEqual({ orderId: 42 });
    request.flush(response);

    expect(result).toEqual(response);
  });
});
