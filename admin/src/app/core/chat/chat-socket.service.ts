import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Subject, Subscription } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from '../auth/auth.service';
import {
  CHAT_HEARTBEAT_INTERVAL_MS,
  CHAT_INVALID_ROOM_MESSAGE,
  CHAT_MAX_RECONNECT_ATTEMPTS,
  CHAT_MESSAGE_TOO_LONG_MESSAGE,
  CHAT_RECONNECT_BASE_DELAY_MS,
  CHAT_RECONNECT_JITTER,
  CHAT_RECONNECT_MAX_DELAY_MS,
  ChatTicketRequest,
  ChatTicketResponse,
  ClientFrame,
  ClientMessageFrame,
  ConnectionState,
  ErrorFrame,
  HistoryFrame,
  OnlineUsersFrame,
  PresenceFrame,
  ServerFrame,
  ServerMessageFrame,
  isValidChatRoomId,
  parseServerFrame,
  readFrameType,
} from './chat.models';

const SOCKET_CONNECTING = 0;
const SOCKET_OPEN = 1;

export function computeReconnectDelay(attempt: number, random: () => number = Math.random): number {
  const safeAttempt = Math.max(1, Math.floor(attempt));
  const base = Math.min(
    CHAT_RECONNECT_BASE_DELAY_MS * 2 ** (safeAttempt - 1),
    CHAT_RECONNECT_MAX_DELAY_MS,
  );
  const jitterFactor = 1 + (random() * 2 - 1) * CHAT_RECONNECT_JITTER;
  return Math.round(Math.max(0, Math.min(base * jitterFactor, CHAT_RECONNECT_MAX_DELAY_MS)));
}

@Injectable({ providedIn: 'root' })
export class ChatSocketService {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  private readonly state = signal<ConnectionState>('offline');
  private readonly roomErrorState = signal<string | null>(null);

  readonly connectionState = this.state.asReadonly();
  readonly roomError = this.roomErrorState.asReadonly();

  private readonly onlineUsersSubject = new Subject<OnlineUsersFrame>();
  private readonly historySubject = new Subject<HistoryFrame>();
  private readonly messageSubject = new Subject<ServerMessageFrame>();
  private readonly presenceSubject = new Subject<PresenceFrame>();
  private readonly errorSubject = new Subject<ErrorFrame>();

  readonly onlineUsers$ = this.onlineUsersSubject.asObservable();
  readonly history$ = this.historySubject.asObservable();
  readonly messages$ = this.messageSubject.asObservable();
  readonly presence$ = this.presenceSubject.asObservable();
  readonly errors$ = this.errorSubject.asObservable();

  private socket: WebSocket | null = null;
  private roomId: string | null = null;
  private ticketSubscription: Subscription | null = null;
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private failedAttempts = 0;
  private generation = 0;
  private destroyed = false;

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.destroyed = true;
      this.disconnect();
    });
  }

  connect(roomId: string): void {
    if (this.destroyed) return;
    this.closeTransport();
    this.roomId = roomId;
    this.failedAttempts = 0;
    this.roomErrorState.set(null);

    if (!isValidChatRoomId(roomId)) {
      this.state.set('error');
      this.roomErrorState.set(CHAT_INVALID_ROOM_MESSAGE);
      return;
    }
    this.openConnection(false);
  }

  disconnect(): void {
    this.closeTransport();
    this.roomId = null;
    this.failedAttempts = 0;
    this.roomErrorState.set(null);
    this.state.set('offline');
  }

  sendMessage(content: string): boolean {
    const socket = this.socket;
    if (this.state() !== 'connected' || !socket || socket.readyState !== SOCKET_OPEN) {
      return false;
    }
    const frame: ClientMessageFrame = { type: 'MESSAGE', content };
    return this.sendFrame(socket, frame);
  }

  private openConnection(isRetry: boolean): void {
    const roomId = this.roomId;
    if (!roomId) return;
    this.state.set(isRetry ? 'reconnecting' : 'connecting');
    this.clearReconnectTimer();
    this.ticketSubscription?.unsubscribe();
    const generation = ++this.generation;
    const body: ChatTicketRequest = { roomId };

    this.ticketSubscription = this.http
      .post<ChatTicketResponse>(`${environment.apiBaseUrl}/api/chat/tickets`, body)
      .subscribe({
        next: (response) => {
          if (generation !== this.generation) return;
          if (typeof response?.ticket !== 'string' || response.ticket.length === 0) {
            this.handleAttemptFailure(generation);
            return;
          }
          this.openSocket(roomId, response.ticket, generation);
        },
        error: (error: unknown) => {
          if (generation !== this.generation) return;
          if (error instanceof HttpErrorResponse && error.status === 401) {
            this.failedAttempts = 0;
            this.state.set('offline');
            return;
          }
          this.handleAttemptFailure(generation);
        },
      });
  }

  private openSocket(roomId: string, ticket: string, generation: number): void {
    const base = environment.apiBaseUrl.replace(/^http/, 'ws');
    const url = `${base}/chat?room=${encodeURIComponent(roomId)}&ticket=${encodeURIComponent(ticket)}`;
    let socket: WebSocket;
    try {
      socket = new WebSocket(url);
    } catch {
      this.handleAttemptFailure(generation);
      return;
    }

    this.socket = socket;
    socket.onopen = () => this.handleOpen(socket, generation);
    socket.onmessage = (event: MessageEvent) =>
      this.handleSocketMessage(socket, generation, event.data);
    socket.onerror = () => this.handleSocketError(socket, generation);
    socket.onclose = (event: CloseEvent) => this.handleSocketClose(socket, generation, event.code);
  }

  private handleOpen(socket: WebSocket, generation: number): void {
    if (generation !== this.generation || this.socket !== socket) return;
    this.failedAttempts = 0;
    this.state.set('connected');
    this.startHeartbeat(socket, generation);
  }

  private handleSocketMessage(socket: WebSocket, generation: number, data: unknown): void {
    if (generation !== this.generation || this.socket !== socket) return;
    if (typeof data !== 'string') {
      console.debug('[ChatSocket] Ignoring non-text frame');
      return;
    }
    const frame = parseServerFrame(data);
    if (!frame) {
      console.debug('[ChatSocket] Ignoring unknown or invalid frame', readFrameType(data));
      return;
    }
    this.dispatchFrame(frame);
  }

  private handleSocketError(socket: WebSocket, generation: number): void {
    if (generation !== this.generation || this.socket !== socket) return;
    // Browsers follow a socket error with a close event; reconnect from the close handler.
    console.debug('[ChatSocket] Socket error');
  }

  private handleSocketClose(socket: WebSocket, generation: number, code: number): void {
    if (generation !== this.generation || this.socket !== socket) return;
    this.stopHeartbeat();
    this.clearReconnectTimer();
    this.detachSocket(socket);
    this.socket = null;

    if (code === 4001) {
      this.failedAttempts = 0;
      this.state.set('offline');
      this.auth.logout();
      void this.router.navigate(['/login']);
      return;
    }
    if (code === 4002) {
      this.failedAttempts = 0;
      this.state.set('error');
      this.roomErrorState.set(CHAT_INVALID_ROOM_MESSAGE);
      return;
    }
    if (code === 1000) {
      this.failedAttempts = 0;
      this.state.set('offline');
      return;
    }
    if (code === 4003) {
      this.errorSubject.next({
        type: 'ERROR',
        code: '4003',
        message: CHAT_MESSAGE_TOO_LONG_MESSAGE,
      });
    }
    this.handleAttemptFailure(generation);
  }

  private handleAttemptFailure(generation: number): void {
    if (generation !== this.generation) return;
    this.stopHeartbeat();
    this.clearReconnectTimer();
    this.socket = null;
    this.failedAttempts += 1;

    if (this.failedAttempts >= CHAT_MAX_RECONNECT_ATTEMPTS) {
      this.failedAttempts = 0;
      this.state.set('offline');
      return;
    }

    this.state.set('reconnecting');
    const delay = computeReconnectDelay(this.failedAttempts);
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      if (generation !== this.generation) return;
      this.openConnection(true);
    }, delay);
  }

  private dispatchFrame(frame: ServerFrame): void {
    switch (frame.type) {
      case 'ONLINE_USERS':
        this.onlineUsersSubject.next(frame);
        break;
      case 'HISTORY':
        this.historySubject.next(frame);
        break;
      case 'MESSAGE':
        this.messageSubject.next(frame);
        break;
      case 'PRESENCE':
        this.presenceSubject.next(frame);
        break;
      case 'ERROR':
        this.errorSubject.next(frame);
        break;
    }
  }

  private startHeartbeat(socket: WebSocket, generation: number): void {
    this.stopHeartbeat();
    this.heartbeatTimer = setInterval(() => {
      if (generation !== this.generation || this.socket !== socket) return;
      if (socket.readyState !== SOCKET_OPEN) return;
      this.sendFrame(socket, { type: 'PING' });
    }, CHAT_HEARTBEAT_INTERVAL_MS);
  }

  private stopHeartbeat(): void {
    if (this.heartbeatTimer !== null) {
      clearInterval(this.heartbeatTimer);
      this.heartbeatTimer = null;
    }
  }

  private clearReconnectTimer(): void {
    if (this.reconnectTimer !== null) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
  }

  private sendFrame(socket: WebSocket, frame: ClientFrame): boolean {
    try {
      socket.send(JSON.stringify(frame));
      return true;
    } catch {
      console.debug('[ChatSocket] Could not send frame', frame.type);
      return false;
    }
  }

  private closeTransport(): void {
    this.generation += 1;
    this.clearReconnectTimer();
    this.stopHeartbeat();
    this.ticketSubscription?.unsubscribe();
    this.ticketSubscription = null;

    const socket = this.socket;
    this.socket = null;
    if (!socket) return;
    this.detachSocket(socket);
    if (socket.readyState === SOCKET_OPEN || socket.readyState === SOCKET_CONNECTING) {
      try {
        socket.close(1000);
      } catch {
        // The socket is already unusable; teardown continues.
      }
    }
  }

  private detachSocket(socket: WebSocket): void {
    socket.onopen = null;
    socket.onmessage = null;
    socket.onerror = null;
    socket.onclose = null;
  }
}
