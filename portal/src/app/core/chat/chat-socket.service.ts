import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, OnDestroy, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, Subject, Subscription } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from '../auth/auth.service';
import {
  CHAT_CONTENT_TOO_LONG_MESSAGE,
  ClientFrame,
  ErrorFrame,
  MAX_CHAT_CONTENT_LENGTH,
  OutgoingMessageFrame,
  PingFrame,
  ServerFrame,
  TicketRequest,
  TicketResponse,
  isValidChatRoom,
  parseServerFrame,
} from './chat.models';

export type ConnectionState = 'connecting' | 'connected' | 'reconnecting' | 'offline' | 'error';

export const HEARTBEAT_INTERVAL_MS = 30_000;
export const RECONNECT_BASE_DELAY_MS = 1_000;
export const RECONNECT_MAX_DELAY_MS = 30_000;
export const RECONNECT_MAX_ATTEMPTS = 5;
export const RECONNECT_JITTER_RATIO = 0.2;

export const CLOSE_NORMAL = 1_000;
export const CLOSE_UNAUTHORIZED = 4_001;
export const CLOSE_INVALID_ROOM = 4_002;
export const CLOSE_MESSAGE_TOO_LONG = 4_003;

export function buildChatSocketUrl(roomId: string, ticket: string): string {
  const base = environment.apiBaseUrl.replace(/^http/, 'ws');
  return `${base}/chat?room=${encodeURIComponent(roomId)}&ticket=${encodeURIComponent(ticket)}`;
}

export function computeReconnectDelay(attempt: number, random: () => number = Math.random): number {
  const exponent = Math.max(0, attempt - 1);
  const base = Math.min(RECONNECT_BASE_DELAY_MS * 2 ** exponent, RECONNECT_MAX_DELAY_MS);
  const jitterFactor = 1 - RECONNECT_JITTER_RATIO + random() * RECONNECT_JITTER_RATIO * 2;
  return Math.min(RECONNECT_MAX_DELAY_MS, Math.round(base * jitterFactor));
}

@Injectable({ providedIn: 'root' })
export class ChatSocketService implements OnDestroy {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  private readonly state = signal<ConnectionState>('offline');
  private readonly framesSubject = new Subject<ServerFrame>();

  readonly connectionState = this.state.asReadonly();
  readonly frames$: Observable<ServerFrame> = this.framesSubject.asObservable();

  private socket: WebSocket | null = null;
  private socketOpen = false;
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private ticketSubscription: Subscription | null = null;
  private generation = 0;
  private attempts = 0;

  ngOnDestroy(): void {
    this.teardown();
    this.framesSubject.complete();
  }

  connect(roomId: string): void {
    this.teardown();
    this.attempts = 0;
    if (!isValidChatRoom(roomId)) {
      this.state.set('error');
      return;
    }
    this.state.set('connecting');
    this.requestTicketAndOpen(roomId, this.generation);
  }

  disconnect(): void {
    this.teardown();
  }

  sendMessage(content: string): boolean {
    if (!this.socketOpen || !this.socket) return false;
    if (content.trim().length === 0 || content.length > MAX_CHAT_CONTENT_LENGTH) return false;
    const frame: OutgoingMessageFrame = { type: 'MESSAGE', content };
    try {
      this.sendFrame(this.socket, frame);
      return true;
    } catch {
      return false;
    }
  }

  private requestTicketAndOpen(roomId: string, generation: number): void {
    if (generation !== this.generation) return;
    this.ticketSubscription?.unsubscribe();
    const body: TicketRequest = { roomId };
    this.ticketSubscription = this.http
      .post<TicketResponse>(`${environment.apiBaseUrl}/api/chat/tickets`, body)
      .subscribe({
        next: (response) => {
          if (generation !== this.generation) return;
          this.ticketSubscription = null;
          const ticket = response?.ticket;
          if (typeof ticket !== 'string' || ticket.length === 0) {
            this.handleConnectionFailure(roomId, generation);
            return;
          }
          this.openSocket(roomId, ticket, generation);
        },
        error: (error: unknown) => {
          if (generation !== this.generation) return;
          this.ticketSubscription = null;
          if (error instanceof HttpErrorResponse && error.status === 401) {
            this.state.set('offline');
            return;
          }
          if (
            error instanceof HttpErrorResponse &&
            (error.status === 403 || error.status === 404)
          ) {
            this.state.set('error');
            return;
          }
          this.handleConnectionFailure(roomId, generation);
        },
      });
  }

  private openSocket(roomId: string, ticket: string, generation: number): void {
    if (generation !== this.generation) return;
    let socket: WebSocket;
    try {
      socket = new WebSocket(buildChatSocketUrl(roomId, ticket));
    } catch {
      this.handleConnectionFailure(roomId, generation);
      return;
    }

    this.socket = socket;
    this.socketOpen = false;

    socket.onopen = () => {
      if (this.socket !== socket || generation !== this.generation) return;
      this.socketOpen = true;
      this.attempts = 0;
      this.state.set('connected');
      this.startHeartbeat();
    };

    socket.onmessage = (event: MessageEvent) => {
      if (this.socket !== socket || generation !== this.generation) return;
      if (typeof event.data !== 'string') {
        console.debug('[chat] Ignoring non-text frame');
        return;
      }
      const frame = parseServerFrame(event.data);
      if (!frame) {
        console.debug('[chat] Ignoring unknown or malformed frame');
        return;
      }
      this.framesSubject.next(frame);
    };

    socket.onerror = () => {
      if (this.socket !== socket || generation !== this.generation) return;
      console.debug('[chat] WebSocket transport error');
    };

    socket.onclose = (event: CloseEvent) => {
      if (this.socket !== socket || generation !== this.generation) return;
      this.stopHeartbeat();
      this.socket = null;
      this.socketOpen = false;
      this.handleSocketClose(event.code, roomId, generation);
    };
  }

  private handleSocketClose(code: number, roomId: string, generation: number): void {
    if (code === CLOSE_NORMAL) {
      this.state.set('offline');
      return;
    }
    if (code === CLOSE_UNAUTHORIZED) {
      this.state.set('offline');
      this.auth.logout();
      void this.router.navigate(['/login']);
      return;
    }
    if (code === CLOSE_INVALID_ROOM) {
      this.state.set('error');
      return;
    }
    if (code === CLOSE_MESSAGE_TOO_LONG) {
      const errorFrame: ErrorFrame = {
        type: 'ERROR',
        code: '4003',
        message: CHAT_CONTENT_TOO_LONG_MESSAGE,
      };
      this.framesSubject.next(errorFrame);
    }
    this.handleConnectionFailure(roomId, generation);
  }

  private handleConnectionFailure(roomId: string, generation: number): void {
    if (generation !== this.generation) return;
    this.attempts += 1;
    if (this.attempts >= RECONNECT_MAX_ATTEMPTS) {
      this.state.set('offline');
      return;
    }
    this.state.set('reconnecting');
    const delay = computeReconnectDelay(this.attempts);
    this.clearReconnectTimer();
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      if (generation !== this.generation) return;
      this.requestTicketAndOpen(roomId, generation);
    }, delay);
  }

  private startHeartbeat(): void {
    this.stopHeartbeat();
    this.heartbeatTimer = setInterval(() => {
      if (!this.socketOpen || !this.socket) return;
      const frame: PingFrame = { type: 'PING' };
      try {
        this.sendFrame(this.socket, frame);
      } catch {
        // A failed heartbeat send surfaces through the socket close event.
      }
    }, HEARTBEAT_INTERVAL_MS);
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

  private teardown(): void {
    this.generation += 1;
    this.stopHeartbeat();
    this.clearReconnectTimer();
    this.ticketSubscription?.unsubscribe();
    this.ticketSubscription = null;
    const socket = this.socket;
    this.socket = null;
    this.socketOpen = false;
    this.state.set('offline');
    if (!socket) return;
    socket.onopen = null;
    socket.onmessage = null;
    socket.onerror = null;
    socket.onclose = null;
    try {
      socket.close(CLOSE_NORMAL);
    } catch {
      // The socket may already be closed or unusable.
    }
  }

  private sendFrame(socket: WebSocket, frame: ClientFrame): void {
    socket.send(JSON.stringify(frame));
  }
}
