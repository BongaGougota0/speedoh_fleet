import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Subject, Subscription } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from '../auth/auth.service';
import { computeReconnectDelay } from '../realtime/reconnect.util';
import {
  ClientPingFrame,
  ClientViewportFrame,
  FLEET_FORBIDDEN_MESSAGE,
  FLEET_HEARTBEAT_INTERVAL_MS,
  FLEET_MAX_RECONNECT_ATTEMPTS,
  FleetClientFrame,
  FleetConnectionState,
  FleetErrorFrame,
  FleetServerFrame,
  FleetTicketResponse,
  FleetViewport,
  LocationFrame,
  RemovedFrame,
  SnapshotFrame,
  parseFleetServerFrame,
  readFrameType,
} from './fleet.models';

const SOCKET_CONNECTING = 0;
const SOCKET_OPEN = 1;
const FLEET_TICKETS_URL = `${environment.apiBaseUrl}/api/fleet/tickets`;

@Injectable({ providedIn: 'root' })
export class FleetSocketService {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  private readonly state = signal<FleetConnectionState>('offline');
  private readonly errorMessageState = signal<string | null>(null);

  readonly connectionState = this.state.asReadonly();
  readonly errorMessage = this.errorMessageState.asReadonly();

  private readonly snapshotSubject = new Subject<SnapshotFrame>();
  private readonly locationSubject = new Subject<LocationFrame>();
  private readonly removedSubject = new Subject<RemovedFrame>();
  private readonly errorSubject = new Subject<FleetErrorFrame>();

  readonly snapshots$ = this.snapshotSubject.asObservable();
  readonly locations$ = this.locationSubject.asObservable();
  readonly removals$ = this.removedSubject.asObservable();
  readonly errors$ = this.errorSubject.asObservable();

  private socket: WebSocket | null = null;
  private viewport: FleetViewport | null = null;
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
      this.disconnect();
    });
  }

  connect(viewport: FleetViewport): void {
    if (this.destroyed) return;
    this.closeTransport();
    this.running = true;
    this.viewport = { ...viewport };
    this.failedAttempts = 0;
    this.errorMessageState.set(null);
    this.openConnection(false);
  }

  disconnect(): void {
    this.running = false;
    this.viewport = null;
    this.failedAttempts = 0;
    this.errorMessageState.set(null);
    this.closeTransport();
    this.state.set('offline');
  }

  setViewport(viewport: FleetViewport): void {
    if (this.destroyed) return;
    this.viewport = { ...viewport };
    const socket = this.socket;
    if (this.state() !== 'connected' || !socket || socket.readyState !== SOCKET_OPEN) return;
    this.sendViewport(socket);
  }

  private openConnection(isRetry: boolean): void {
    if (!this.running) return;
    this.state.set(isRetry ? 'reconnecting' : 'connecting');
    this.clearReconnectTimer();
    this.ticketSubscription?.unsubscribe();
    this.ticketSubscription = null;
    const generation = ++this.generation;

    this.ticketSubscription = this.http
      .post<FleetTicketResponse>(FLEET_TICKETS_URL, null)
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
            this.state.set('offline');
            return;
          }
          if (error instanceof HttpErrorResponse && error.status === 403) {
            this.running = false;
            this.failedAttempts = 0;
            this.state.set('error');
            this.errorMessageState.set(FLEET_FORBIDDEN_MESSAGE);
            return;
          }
          this.handleAttemptFailure(generation);
        },
      });
  }

  private openSocket(ticket: string, generation: number): void {
    const base = environment.apiBaseUrl.replace(/^http/, 'ws');
    const url = `${base}/fleet?ticket=${encodeURIComponent(ticket)}`;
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
    this.sendViewport(socket);
  }

  private handleSocketMessage(socket: WebSocket, generation: number, data: unknown): void {
    if (generation !== this.generation || this.socket !== socket) return;
    if (typeof data !== 'string') {
      console.debug('[FleetSocket] Ignoring non-text frame');
      return;
    }
    const frame = parseFleetServerFrame(data);
    if (!frame) {
      console.debug('[FleetSocket] Ignoring unknown or invalid frame', readFrameType(data));
      return;
    }
    this.dispatchFrame(frame);
  }

  private handleSocketError(socket: WebSocket, generation: number): void {
    if (generation !== this.generation || this.socket !== socket) return;
    // Browsers follow a socket error with a close event; reconnect from the close handler.
    console.debug('[FleetSocket] Socket error');
  }

  private handleSocketClose(socket: WebSocket, generation: number, code: number): void {
    if (generation !== this.generation || this.socket !== socket) return;
    this.stopHeartbeat();
    this.clearReconnectTimer();
    this.detachSocket(socket);
    this.socket = null;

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

    if (this.failedAttempts >= FLEET_MAX_RECONNECT_ATTEMPTS) {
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

  private dispatchFrame(frame: FleetServerFrame): void {
    switch (frame.type) {
      case 'SNAPSHOT':
        this.snapshotSubject.next(frame);
        break;
      case 'LOCATION':
        this.locationSubject.next(frame);
        break;
      case 'REMOVED':
        this.removedSubject.next(frame);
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
      const frame: ClientPingFrame = { type: 'PING' };
      this.sendFrame(socket, frame);
    }, FLEET_HEARTBEAT_INTERVAL_MS);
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

  private sendViewport(socket: WebSocket): void {
    const viewport = this.viewport;
    if (!viewport) return;
    const frame: ClientViewportFrame = {
      type: 'VIEWPORT',
      latitude: viewport.latitude,
      longitude: viewport.longitude,
      radiusKm: viewport.radiusKm,
    };
    this.sendFrame(socket, frame);
  }

  private sendFrame(socket: WebSocket, frame: FleetClientFrame): boolean {
    try {
      socket.send(JSON.stringify(frame));
      return true;
    } catch {
      console.debug('[FleetSocket] Could not send frame', frame.type);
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
