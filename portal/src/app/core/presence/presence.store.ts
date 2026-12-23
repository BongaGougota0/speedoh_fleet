import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { environment } from '../../../environments/environment';
import { ConversationResponse, PresenceEvent } from '../chat/chat.models';
import { isUnauthorized, problemDetailMessage } from '../http/problem-detail';
import { ToastService } from '../toast/toast.service';

export const CONVERSATIONS_ERROR_FALLBACK = 'Could not load conversations.';

@Injectable({ providedIn: 'root' })
export class PresenceStore {
  private readonly http = inject(HttpClient);
  private readonly toast = inject(ToastService);

  private readonly conversationsState = signal<readonly ConversationResponse[]>([]);
  private readonly loadingState = signal(false);
  private readonly onlineIdsState = signal<ReadonlySet<string>>(new Set());
  private conversationsSubscription: Subscription | null = null;
  private conversationsGeneration = 0;

  readonly conversations = this.conversationsState.asReadonly();
  readonly conversationsLoading = this.loadingState.asReadonly();
  readonly onlineUserIds = computed<readonly string[]>(() => Array.from(this.onlineIdsState()));
  readonly onlineCounterpartCount = computed(() => {
    const online = this.onlineIdsState();
    const counterparts = new Set<string>();
    for (const conversation of this.conversationsState()) {
      const counterpartId = String(conversation.counterpart.userId);
      if (online.has(counterpartId)) counterparts.add(counterpartId);
    }
    return counterparts.size;
  });

  refreshConversations(): void {
    this.conversationsSubscription?.unsubscribe();
    this.conversationsSubscription = null;
    const generation = ++this.conversationsGeneration;
    this.loadingState.set(true);
    this.conversationsSubscription = this.http
      .get<ConversationResponse[]>(`${environment.apiBaseUrl}/api/chat/conversations`)
      .subscribe({
        next: (conversations) => {
          if (generation !== this.conversationsGeneration) return;
          this.conversationsSubscription = null;
          this.conversationsState.set(conversations ?? []);
          this.loadingState.set(false);
        },
        error: (error: unknown) => {
          if (generation !== this.conversationsGeneration) return;
          this.conversationsSubscription = null;
          this.loadingState.set(false);
          if (isUnauthorized(error)) return;
          this.toast.error(problemDetailMessage(error, CONVERSATIONS_ERROR_FALLBACK));
        },
      });
  }

  isOnline(userId: number | string | null | undefined): boolean {
    if (userId === null || userId === undefined) return false;
    return this.onlineIdsState().has(String(userId));
  }

  roomsForOrder(orderId: number): readonly ConversationResponse[] {
    return this.conversationsState().filter((conversation) => conversation.orderId === orderId);
  }

  setOnlineUsers(userIds: readonly string[]): void {
    const next = new Set<string>();
    for (const userId of userIds) {
      if (typeof userId === 'string' && userId.length > 0) next.add(userId);
    }
    this.onlineIdsState.set(next);
  }

  applyPresence(event: PresenceEvent, userId: string): void {
    if (typeof userId !== 'string' || userId.length === 0) return;
    this.onlineIdsState.update((current) => {
      if (event === 'ONLINE') {
        if (current.has(userId)) return current;
        const next = new Set(current);
        next.add(userId);
        return next;
      }
      if (!current.has(userId)) return current;
      const next = new Set(current);
      next.delete(userId);
      return next;
    });
  }

  applyRoomOnlineUsers(onlineIds: readonly string[], knownParticipantIds: readonly string[]): void {
    const online = new Set<string>();
    for (const userId of onlineIds) {
      if (typeof userId === 'string' && userId.length > 0) online.add(userId);
    }
    const known = new Set<string>();
    for (const userId of knownParticipantIds) {
      if (typeof userId === 'string' && userId.length > 0) known.add(userId);
    }
    this.onlineIdsState.update((current) => {
      const next = new Set(current);
      let changed = false;
      for (const userId of online) {
        if (!next.has(userId)) {
          next.add(userId);
          changed = true;
        }
      }
      for (const userId of known) {
        if (!online.has(userId) && next.delete(userId)) changed = true;
      }
      return changed ? next : current;
    });
  }

  clearOnlineUsers(): void {
    this.onlineIdsState.set(new Set());
  }

  clear(): void {
    this.conversationsGeneration += 1;
    this.conversationsSubscription?.unsubscribe();
    this.conversationsSubscription = null;
    this.conversationsState.set([]);
    this.loadingState.set(false);
    this.onlineIdsState.set(new Set());
  }
}
