import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, OnDestroy, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Subscription } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from '../auth/auth.service';
import {
  CLOSE_NORMAL,
  CLOSE_UNAUTHORIZED,
  ConnectionState,
  HEARTBEAT_INTERVAL_MS,
  RECONNECT_MAX_ATTEMPTS,
  computeReconnectDelay,
} from '../chat/chat-socket.service';
import { PingFrame } from '../chat/chat.models';
import {
  PresenceServerFrame,
  PresenceTicketResponse,
  parsePresenceServerFrame,
} from './presence.models';
import { PresenceStore } from './presence.store';

export function buildPresenceSocketUrl(ticket: string): string {
  const base = environment.apiBaseUrl.replace(/^http/, 'ws');
  return `${base}/presence?ticket=${encodeURIComponent(ticket)}`;
}

@Injectable({ providedIn: 'root' })
export class PresenceSocketService implements OnDestroy {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly store = inject(PresenceStore);

  private readonly state = signal<ConnectionState>('offline');
  readonly connectionState = this.state.asReadonly();
  readonly onlineUserIds = this.store.onlineUserIds;

  private socket: WebSocket | null = null;
  private socketOpen = false;
  private heartbeatTimer: ReturnType<typeof setInterval> | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private ticketSubscription: Subscription | null = null;
  private generation = 0;
  private attempts = 0;
  private running = false;

  ngOnDestroy(): void {
    this.stop();
  }

  start(): void {
    if (this.running) return;
    this.running = true;
    this.attempts = 0;
    this.state.set('connecting');
    this.requestTicketAndOpen(this.generation);
  }

  stop(): void {
    this.running = false;
    this.teardown();
    this.state.set('offline');
    this.store.clearOnlineUsers();
  }

  private requestTicketAndOpen(generation: number): void {
    if (!this.running || generation !== this.generation) return;
    this.ticketSubscription?.unsubscribe();
    this.ticketSubscription = this.http
      .post<PresenceTicketResponse>(`${environment.apiBaseUrl}/api/presence/tickets`, null)
      .subscribe({
        next: (response) => {
          if (!this.running || generation !== this.generation) return;
          this.ticketSubscription = null;
          const ticket = response?.ticket;
          if (typeof ticket !== 'string' || ticket.length === 0) {
            this.handleConnectionFailure(generation);
            return;
          }
          this.openSocket(ticket, generation);
        },
        error: (error: unknown) => {
          if (!this.running || generation !== this.generation) return;
          this.ticketSubscription = null;
          if (error instanceof HttpErrorResponse && error.status === 401) {
            this.stop();
            return;
          }
          this.handleConnectionFailure(generation);
        },
      });
  }

  private openSocket(ticket: string, generation: number): void {
    if (!this.running || generation !== this.generation) return;
    let socket: WebSocket;
    try {
      socket = new WebSocket(buildPresenceSocketUrl(ticket));
    } catch {
      this.handleConnectionFailure(generation);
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
        console.debug('[presence] Ignoring non-text frame');
        return;
      }
      const frame = parsePresenceServerFrame(event.data);
      if (!frame) {
        console.debug('[presence] Ignoring unknown or malformed frame');
        return;
      }
      this.handleFrame(frame);
    };

    socket.onerror = () => {
      if (this.socket !== socket || generation !== this.generation) return;
      console.debug('[presence] WebSocket transport error');
    };

    socket.onclose = (event: CloseEvent) => {
      if (this.socket !== socket || generation !== this.generation) return;
      this.stopHeartbeat();
      this.socket = null;
      this.socketOpen = false;
      this.handleSocketClose(event.code, generation);
    };
  }

  private handleFrame(frame: PresenceServerFrame): void {
    switch (frame.type) {
      case 'ONLINE_USERS':
        this.store.setOnlineUsers(frame.userIds);
        break;
      case 'PRESENCE':
        this.store.applyPresence(frame.event, frame.userId);
        break;
      case 'ERROR':
        console.debug('[presence] Server error frame', frame.code);
        break;
    }
  }

  private handleSocketClose(code: number, generation: number): void {
    this.store.clearOnlineUsers();
    if (code === CLOSE_NORMAL) {
      this.running = false;
      this.state.set('offline');
      return;
    }
    if (code === CLOSE_UNAUTHORIZED) {
      this.running = false;
      this.state.set('offline');
      this.auth.logout();
      void this.router.navigate(['/login']);
      return;
    }
    this.handleConnectionFailure(generation);
  }

  private handleConnectionFailure(generation: number): void {
    if (!this.running || generation !== this.generation) return;
    this.attempts += 1;
    if (this.attempts >= RECONNECT_MAX_ATTEMPTS) {
      this.running = false;
      this.state.set('offline');
      return;
    }
    this.state.set('reconnecting');
    const delay = computeReconnectDelay(this.attempts);
    this.clearReconnectTimer();
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null;
      if (!this.running || generation !== this.generation) return;
      this.requestTicketAndOpen(generation);
    }, delay);
  }

  private startHeartbeat(): void {
    this.stopHeartbeat();
    this.heartbeatTimer = setInterval(() => {
      if (!this.socketOpen || !this.socket) return;
      const frame: PingFrame = { type: 'PING' };
      try {
        this.socket.send(JSON.stringify(frame));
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
}
