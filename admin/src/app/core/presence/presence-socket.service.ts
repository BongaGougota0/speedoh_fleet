import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { DestroyRef, Injectable, Signal, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Subscription } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from '../auth/auth.service';
import {
  CHAT_HEARTBEAT_INTERVAL_MS,
  CHAT_MAX_RECONNECT_ATTEMPTS,
  ConnectionState,
  PresenceEvent,
  readFrameType,
} from '../chat/chat.models';
import { computeReconnectDelay } from '../chat/reconnect.util';
import { PresenceServerFrame, PresenceTicketResponse, parsePresenceFrame } from './presence.models';

const SOCKET_CONNECTING = 0;
const SOCKET_OPEN = 1;
const PRESENCE_TICKETS_URL = `${environment.apiBaseUrl}/api/presence/tickets`;

@Injectable({ providedIn: 'root' })
export class PresenceSocketService {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  private readonly state = signal<ConnectionState>('offline');
  private readonly onlineSetState = signal<ReadonlySet<string>>(new Set<string>());

  readonly connectionState = this.state.asReadonly();
  readonly onlineUserIds: Signal<ReadonlySet<string>> = this.onlineSetState.asReadonly();

  private socket: WebSocket | null = null;
  private ticketSubscription: Subscription | null = null;
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private running = false;
  private failedAttempts = 0;
  private generation = 0;
  private destroyed = false;

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.destroyed = true;
      this.stop();
    });
  }

  start(): void {
    if (this.destroyed || this.running) return;
    this.running = true;
    this.failedAttempts = 0;
    this.clearOnlineUsers();
    this.openConnection(false);
  }

  stop(): void {
    this.running = false;
    this.failedAttempts = 0;
    this.closeTransport();
    this.clearOnlineUsers();
    this.state.set('offline');
  }

  applyPresence(event: PresenceEvent, userId: string): void {
    if (!userId) return;
    this.onlineSetState.update((current) => {
      const has = current.has(userId);
      if (event === 'ONLINE') {
        if (has) return current;
        const next = new Set(current);
        next.add(userId);
        return next;
      }
      if (!has) return current;
      const next = new Set(current);
      next.delete(userId);
      return next;
    });
  }

  private openConnection(isRetry: boolean): void {
    if (!this.running) return;
    this.state.set(isRetry ? 'reconnecting' : 'connecting');
    this.clearReconnectTimer();
    this.ticketSubscription?.unsubscribe();
    const generation = ++this.generation;

    this.ticketSubscription = this.http
      .post<PresenceTicketResponse>(PRESENCE_TICKETS_URL, null)
      .subscribe({
        next: (response) => {
          if (generation !== this.generation) return;
          if (typeof response?.ticket !== 'string' || response.ticket.length === 0) {
            this.handleAttemptFailure(generation);
            return;
          }
          this.openSocket(response.ticket, generation);
        },
        error: (error: unknown) => {
          if (generation !== this.generation) return;
          if (error instanceof HttpErrorResponse && error.status === 401) {
            this.running = false;
            this.failedAttempts = 0;
            this.clearOnlineUsers();
            this.state.set('offline');
            return;
          }
          this.handleAttemptFailure(generation);
        },
      });
  }

  private openSocket(ticket: string, generation: number): void {
    const base = environment.apiBaseUrl.replace(/^http/, 'ws');
    const url = `${base}/presence?ticket=${encodeURIComponent(ticket)}`;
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
      console.debug('[PresenceSocket] Ignoring non-text frame');
      return;
    }
    const frame = parsePresenceFrame(data);
    if (!frame) {
      console.debug('[PresenceSocket] Ignoring unknown or invalid frame', readFrameType(data));
      return;
    }
    this.dispatchFrame(frame);
  }

  private handleSocketError(socket: WebSocket, generation: number): void {
    if (generation !== this.generation || this.socket !== socket) return;
    // Browsers follow a socket error with a close event; reconnect from the close handler.
    console.debug('[PresenceSocket] Socket error');
  }

  private handleSocketClose(socket: WebSocket, generation: number, code: number): void {
    if (generation !== this.generation || this.socket !== socket) return;
    this.stopHeartbeat();
    this.clearReconnectTimer();
    this.detachSocket(socket);
    this.socket = null;
    this.clearOnlineUsers();

    if (code === 4001) {
      this.running = false;
      this.failedAttempts = 0;
      this.state.set('offline');
      this.auth.logout();
      void this.router.navigate(['/login']);
      return;
    }
    if (code === 1000) {
      this.running = false;
      this.failedAttempts = 0;
      this.state.set('offline');
      return;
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
      this.running = false;
      this.state.set('offline');
      return;
    }
    if (!this.running) return;

    this.state.set('reconnecting');
    const delay = computeReconnectDelay(this.failedAttempts);
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      if (generation !== this.generation || !this.running) return;
      this.openConnection(true);
    }, delay);
  }

  private dispatchFrame(frame: PresenceServerFrame): void {
    switch (frame.type) {
      case 'ONLINE_USERS':
        this.onlineSetState.set(new Set(frame.userIds));
        break;
      case 'PRESENCE':
        this.applyPresence(frame.event, frame.userId);
        break;
      case 'ERROR':
        console.debug('[PresenceSocket] Server error frame', frame.code);
        break;
    }
  }

  private startHeartbeat(socket: WebSocket, generation: number): void {
    this.stopHeartbeat();
    this.heartbeatTimer = setInterval(() => {
      if (generation !== this.generation || this.socket !== socket) return;
      if (socket.readyState !== SOCKET_OPEN) return;
      this.sendPing(socket);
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

  private sendPing(socket: WebSocket): void {
    try {
      socket.send(JSON.stringify({ type: 'PING' }));
    } catch {
      console.debug('[PresenceSocket] Could not send frame PING');
    }
  }

  private clearOnlineUsers(): void {
    this.onlineSetState.set(new Set<string>());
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
