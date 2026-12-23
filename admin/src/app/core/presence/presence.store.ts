import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { ChatApiService } from '../chat/chat-api.service';
import { ConversationResponse, PresenceEvent } from '../chat/chat.models';
import { isUnauthorized, problemDetailMessage } from '../http/problem-detail';
import { ToastService } from '../toast/toast.service';
import { PresenceSocketService } from './presence-socket.service';

@Injectable({ providedIn: 'root' })
export class PresenceStore {
  private readonly chatApi = inject(ChatApiService);
  private readonly presenceSocket = inject(PresenceSocketService);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);

  private readonly conversationsState = signal<readonly ConversationResponse[]>([]);
  private readonly loadingState = signal(false);
  private readonly loadedState = signal(false);

  private subscription: Subscription | null = null;
  private refreshQueued = false;
  private refreshGeneration = 0;

  readonly conversations = this.conversationsState.asReadonly();
  readonly loading = this.loadingState.asReadonly();
  readonly onlineUserIds = this.presenceSocket.onlineUserIds;
  readonly onlineCounterpartCount = computed(() => {
    const onlineIds = this.onlineUserIds();
    const counterparts = new Set<string>();
    for (const conversation of this.conversationsState()) {
      const id = String(conversation.counterpart.userId);
      if (onlineIds.has(id)) counterparts.add(id);
    }
    return counterparts.size;
  });

  constructor() {
    this.destroyRef.onDestroy(() => this.abortRefresh());
  }

  start(): void {
    this.presenceSocket.start();
    this.ensureConversationsLoaded();
  }

  stop(): void {
    this.presenceSocket.stop();
    this.abortRefresh();
    this.conversationsState.set([]);
    this.loadingState.set(false);
    this.loadedState.set(false);
  }

  ensureConversationsLoaded(): void {
    if (this.loadedState() || this.loadingState()) return;
    this.refreshConversations();
  }

  refreshConversations(): void {
    if (this.subscription) {
      this.refreshQueued = true;
      return;
    }
    this.loadConversations();
  }

  applyPresence(event: PresenceEvent, userId: string): void {
    this.presenceSocket.applyPresence(event, userId);
  }

  isOnline(userId: number | null | undefined): boolean {
    if (userId === null || userId === undefined) return false;
    return this.onlineUserIds().has(String(userId));
  }

  roomsForOrder(orderId: number): readonly ConversationResponse[] {
    return this.conversationsState().filter((conversation) => conversation.orderId === orderId);
  }

  private loadConversations(): void {
    const generation = ++this.refreshGeneration;
    this.refreshQueued = false;
    this.loadingState.set(true);

    this.subscription = this.chatApi.getConversations().subscribe({
      next: (conversations) => {
        if (generation !== this.refreshGeneration) return;
        this.finishRefresh();
        this.loadedState.set(true);
        this.conversationsState.set(conversations);
        this.runQueuedRefresh();
      },
      error: (error: unknown) => {
        if (generation !== this.refreshGeneration) return;
        this.finishRefresh();
        if (!isUnauthorized(error)) {
          this.toast.error(problemDetailMessage(error, 'Could not load conversations.'));
        }
        this.runQueuedRefresh();
      },
    });
  }

  private finishRefresh(): void {
    this.subscription = null;
    this.loadingState.set(false);
  }

  private runQueuedRefresh(): void {
    if (!this.refreshQueued) return;
    this.refreshQueued = false;
    this.loadConversations();
  }

  private abortRefresh(): void {
    this.refreshGeneration += 1;
    this.refreshQueued = false;
    this.subscription?.unsubscribe();
    this.subscription = null;
  }
}
