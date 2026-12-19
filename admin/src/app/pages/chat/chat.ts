import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  OnDestroy,
  afterRenderEffect,
  computed,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';
import { AuthService } from '../../core/auth/auth.service';
import { ChatSocketService } from '../../core/chat/chat-socket.service';
import {
  CHAT_MAX_MESSAGE_LENGTH,
  CHAT_MESSAGE_TOO_LONG_MESSAGE,
  CHAT_SEND_FAILED_MESSAGE,
  ChatMessage,
  ConversationResponse,
  ErrorFrame,
  PresenceFrame,
} from '../../core/chat/chat.models';
import { PresenceStore } from '../../core/presence/presence.store';

interface MessageView {
  id: string;
  content: string;
  time: string;
  outgoing: boolean;
}

interface ConversationView {
  roomId: string;
  orderCode: string;
  counterpartName: string;
  preview: string;
  time: string;
  online: boolean;
  active: boolean;
}

const NEAR_BOTTOM_THRESHOLD_PX = 80;

function compareMessages(a: ChatMessage, b: ChatMessage): number {
  const aTime = Date.parse(a.sentAt);
  const bTime = Date.parse(b.sentAt);
  if (!Number.isNaN(aTime) && !Number.isNaN(bTime) && aTime !== bTime) {
    return aTime - bTime;
  }
  if (a.sentAt !== b.sentAt) return a.sentAt < b.sentAt ? -1 : 1;
  return a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
}

function formatLocalTime(sentAt: string | null): string {
  if (!sentAt) return '';
  const date = new Date(sentAt);
  if (Number.isNaN(date.getTime())) return '';
  const hours = String(date.getHours()).padStart(2, '0');
  const minutes = String(date.getMinutes()).padStart(2, '0');
  return `${hours}:${minutes}`;
}

@Component({
  selector: 'app-chat',
  imports: [DashboardShell],
  templateUrl: './chat.html',
  styleUrl: './chat.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Chat implements OnDestroy {
  private readonly socketService = inject(ChatSocketService);
  private readonly presenceStore = inject(PresenceStore);
  private readonly auth = inject(AuthService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly messagesContainer = viewChild<ElementRef<HTMLDivElement>>('messagesContainer');

  private readonly messageMap = new Map<string, ChatMessage>();
  private pendingScroll = false;
  private lastRouteRoom: string | null | undefined = undefined;
  private lastSentContent: string | null = null;

  protected readonly connectionState = this.socketService.connectionState;
  protected readonly roomError = this.socketService.roomError;
  protected readonly room = signal<string | null>(null);
  protected readonly messages = signal<readonly ChatMessage[]>([]);
  protected readonly draft = signal('');
  protected readonly composerError = signal<string | null>(null);

  private readonly currentUserId = computed(() => {
    const user = this.auth.user();
    return user ? String(user.id) : null;
  });

  protected readonly messageViews = computed<readonly MessageView[]>(() => {
    const currentUserId = this.currentUserId();
    return this.messages().map((message) => ({
      id: message.id,
      content: message.content,
      time: formatLocalTime(message.sentAt),
      outgoing: currentUserId !== null && message.senderId === currentUserId,
    }));
  });

  protected readonly conversationViews = computed<readonly ConversationView[]>(() => {
    const activeRoom = this.room();
    return this.presenceStore.conversations().map((conversation) => ({
      roomId: conversation.roomId,
      orderCode: conversation.orderCode,
      counterpartName: conversation.counterpart.name,
      preview: conversation.lastMessagePreview ?? 'No messages yet',
      time: formatLocalTime(conversation.lastMessageAt),
      online: this.presenceStore.isOnline(conversation.counterpart.userId),
      active: conversation.roomId === activeRoom,
    }));
  });

  protected readonly activeConversation = computed<ConversationResponse | null>(() => {
    const roomId = this.room();
    if (!roomId) return null;
    return (
      this.presenceStore.conversations().find((conversation) => conversation.roomId === roomId) ??
      null
    );
  });

  protected readonly headerTitle = computed(() => {
    const conversation = this.activeConversation();
    if (!conversation) return 'Conversation';
    return `${conversation.orderCode} · ${conversation.counterpart.name}`;
  });

  protected readonly counterpartOnline = computed(() => {
    const conversation = this.activeConversation();
    return conversation ? this.presenceStore.isOnline(conversation.counterpart.userId) : false;
  });

  protected readonly sendDisabled = computed(
    () => this.connectionState() !== 'connected' || this.draft().trim().length === 0,
  );

  constructor() {
    this.socketService.onlineUsers$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.applyRoomOnlineUsers(frame.userIds));

    this.socketService.history$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.upsertMessages(frame.messages));

    this.socketService.messages$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.upsertMessages([frame.message]));

    this.socketService.presence$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.applyPresence(frame));

    this.socketService.errors$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.showServerError(frame));

    this.presenceStore.refreshConversations();

    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      this.enterRoom(params.get('room'));
    });

    afterRenderEffect(() => {
      if (this.messages().length === 0) return;
      untracked(() => {
        if (!this.pendingScroll) return;
        this.pendingScroll = false;
        const container = this.messagesContainer()?.nativeElement;
        if (container) container.scrollTop = container.scrollHeight;
      });
    });
  }

  ngOnDestroy(): void {
    this.socketService.disconnect();
  }

  protected selectConversation(roomId: string): void {
    void this.router.navigate(['/chat'], { queryParams: { room: roomId } });
  }

  protected onDraftInput(event: Event): void {
    const target = event.target as HTMLInputElement | null;
    this.draft.set(target?.value ?? '');
  }

  protected onSubmit(event: Event): void {
    event.preventDefault();
    if (this.sendDisabled()) return;
    const content = this.draft().trim();
    if (!content) return;
    if (content.length > CHAT_MAX_MESSAGE_LENGTH) {
      this.composerError.set(CHAT_MESSAGE_TOO_LONG_MESSAGE);
      return;
    }
    if (!this.socketService.sendMessage(content)) {
      this.composerError.set(CHAT_SEND_FAILED_MESSAGE);
      return;
    }
    this.lastSentContent = content;
    this.draft.set('');
    this.composerError.set(null);
  }

  private enterRoom(roomId: string | null): void {
    if (this.lastRouteRoom === roomId) return;
    this.lastRouteRoom = roomId;
    this.startRoom(roomId);
  }

  private startRoom(roomId: string | null): void {
    this.room.set(roomId);
    this.messageMap.clear();
    this.messages.set([]);
    this.draft.set('');
    this.composerError.set(null);
    this.lastSentContent = null;
    this.pendingScroll = false;

    if (roomId === null) {
      this.socketService.disconnect();
      return;
    }
    this.socketService.connect(roomId);
    if (!this.activeConversation() && !this.presenceStore.loading()) {
      this.presenceStore.refreshConversations();
    }
  }

  private applyRoomOnlineUsers(userIds: readonly string[]): void {
    const online = new Set(userIds);
    const participants = new Set<string>();
    const currentUser = this.auth.user();
    if (currentUser) participants.add(String(currentUser.id));
    const counterpart = this.activeConversation()?.counterpart;
    if (counterpart) participants.add(String(counterpart.userId));

    for (const participant of participants) {
      this.presenceStore.applyPresence(online.has(participant) ? 'ONLINE' : 'OFFLINE', participant);
    }
  }

  private applyPresence(frame: PresenceFrame): void {
    this.presenceStore.applyPresence(frame.event, frame.userId);
  }

  private upsertMessages(incoming: readonly ChatMessage[]): void {
    if (incoming.length === 0) return;
    const nearBottom = this.isNearBottom();
    const currentUserId = this.currentUserId();
    let changed = false;

    for (const message of incoming) {
      if (this.messageMap.has(message.id)) continue;
      this.messageMap.set(message.id, message);
      changed = true;
      if (
        currentUserId !== null &&
        message.senderId === currentUserId &&
        this.lastSentContent !== null &&
        message.content === this.lastSentContent
      ) {
        this.lastSentContent = null;
      }
    }
    if (!changed) return;
    if (nearBottom) this.pendingScroll = true;
    this.messages.set(Array.from(this.messageMap.values()).sort(compareMessages));
  }

  private showServerError(frame: ErrorFrame): void {
    this.composerError.set(frame.message);
    const sentContent = this.lastSentContent;
    this.lastSentContent = null;
    if (!this.draft().trim() && sentContent !== null) {
      this.draft.set(sentContent);
    }
  }

  private isNearBottom(): boolean {
    const container = this.messagesContainer()?.nativeElement;
    if (!container) return true;
    return (
      container.scrollHeight - container.scrollTop - container.clientHeight <=
      NEAR_BOTTOM_THRESHOLD_PX
    );
  }
}
