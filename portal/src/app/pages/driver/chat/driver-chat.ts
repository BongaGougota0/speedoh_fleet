import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { ChatSocketService } from '../../../core/chat/chat-socket.service';
import {
  CHAT_CONTENT_TOO_LONG_MESSAGE,
  ChatMessage,
  ConversationResponse,
  MAX_CHAT_CONTENT_LENGTH,
  ServerFrame,
  compareChatMessages,
} from '../../../core/chat/chat.models';
import { PresenceStore } from '../../../core/presence/presence.store';

export const ROOM_ERROR_MESSAGE = 'This chat room is invalid or unavailable.';
const SEND_FAILED_MESSAGE = 'Message could not be sent';
const NEAR_BOTTOM_THRESHOLD_PX = 64;
const HEADER_FALLBACK = 'Conversation';

interface ChatMessageView extends ChatMessage {
  outgoing: boolean;
  time: string;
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

function formatChatTime(sentAt: string | null | undefined): string {
  if (!sentAt) return '';
  const date = new Date(sentAt);
  if (Number.isNaN(date.getTime())) return '';
  const hours = String(date.getHours()).padStart(2, '0');
  const minutes = String(date.getMinutes()).padStart(2, '0');
  return `${hours}:${minutes}`;
}

@Component({
  selector: 'app-driver-chat',
  templateUrl: './driver-chat.html',
  styleUrl: './driver-chat.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DriverChat implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly socket = inject(ChatSocketService);
  private readonly chatStore = inject(PresenceStore);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);

  protected readonly roomId = signal<string | null>(null);
  protected readonly hasRoom = computed(() => this.roomId() !== null);
  protected readonly connectionState = this.socket.connectionState;
  protected readonly messages = signal<ChatMessage[]>([]);
  protected readonly draft = signal('');
  protected readonly frameError = signal<string | null>(null);

  private readonly messagesList = viewChild<ElementRef<HTMLElement>>('messagesList');
  private readonly currentUserId = computed(() => {
    const user = this.auth.user();
    return user ? String(user.id) : '';
  });
  protected readonly activeConversation = computed<ConversationResponse | null>(() => {
    const roomId = this.roomId();
    if (roomId === null) return null;
    return (
      this.chatStore.conversations().find((conversation) => conversation.roomId === roomId) ?? null
    );
  });
  protected readonly counterpartOnline = computed(() => {
    const conversation = this.activeConversation();
    return conversation ? this.chatStore.isOnline(conversation.counterpart.userId) : false;
  });
  protected readonly headerTitle = computed(() => {
    const conversation = this.activeConversation();
    if (!conversation) return HEADER_FALLBACK;
    return `${conversation.orderCode} · ${conversation.counterpart.name}`;
  });
  protected readonly conversationViews = computed<ConversationView[]>(() => {
    const activeRoomId = this.roomId();
    return this.chatStore.conversations().map((conversation) => ({
      roomId: conversation.roomId,
      orderCode: conversation.orderCode,
      counterpartName: conversation.counterpart.name,
      preview: conversation.lastMessagePreview ?? 'No messages yet',
      time: formatChatTime(conversation.lastMessageAt),
      online: this.chatStore.isOnline(conversation.counterpart.userId),
      active: conversation.roomId === activeRoomId,
    }));
  });

  private readonly participantIds = computed(() => {
    const ids: string[] = [];
    const current = this.currentUserId();
    if (current.length > 0) ids.push(current);
    const counterpartId = this.activeConversation()?.counterpart.userId;
    if (counterpartId !== null && counterpartId !== undefined) ids.push(String(counterpartId));
    return ids;
  });

  private activeRoom: string | null | undefined = undefined;
  private lastSentContent: string | null = null;

  protected readonly messageViews = computed<ChatMessageView[]>(() => {
    const userId = this.currentUserId();
    return this.messages().map((message) => ({
      ...message,
      outgoing: userId.length > 0 && message.senderId === userId,
      time: formatChatTime(message.sentAt),
    }));
  });

  protected readonly canSend = computed(
    () => this.connectionState() === 'connected' && this.draft().trim().length > 0,
  );

  protected readonly composerError = computed(() =>
    this.connectionState() === 'error' ? ROOM_ERROR_MESSAGE : this.frameError(),
  );

  constructor() {
    this.destroyRef.onDestroy(() => this.socket.disconnect());
  }

  ngOnInit(): void {
    this.socket.frames$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.handleFrame(frame));
    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      this.enterRoom(params.get('room'));
    });
    this.chatStore.refreshConversations();
  }

  protected selectConversation(roomId: string): void {
    if (roomId === this.roomId()) return;
    void this.router.navigate(['/driver/chat'], { queryParams: { room: roomId } });
  }

  protected onDraftInput(event: Event): void {
    const target = event.target;
    if (target instanceof HTMLInputElement) {
      this.draft.set(target.value);
    }
  }

  protected submit(event: Event): void {
    event.preventDefault();
    this.sendDraft();
  }

  private enterRoom(room: string | null): void {
    if (this.activeRoom === room) return;
    this.activeRoom = room;
    this.roomId.set(room);
    this.messages.set([]);
    this.frameError.set(null);
    this.lastSentContent = null;
    if (room === null) {
      this.socket.disconnect();
      return;
    }
    this.socket.connect(room);
  }

  private handleFrame(frame: ServerFrame): void {
    switch (frame.type) {
      case 'ONLINE_USERS':
        this.chatStore.applyRoomOnlineUsers(frame.userIds, this.participantIds());
        break;
      case 'HISTORY':
        this.applyMessageBatch(frame.messages);
        break;
      case 'MESSAGE':
        if (
          this.lastSentContent !== null &&
          frame.message.senderId === this.currentUserId() &&
          frame.message.content === this.lastSentContent
        ) {
          this.lastSentContent = null;
        }
        this.applyMessageBatch([frame.message]);
        break;
      case 'PRESENCE':
        this.chatStore.applyPresence(frame.event, frame.userId);
        break;
      case 'ERROR': {
        this.frameError.set(frame.message.trim() || SEND_FAILED_MESSAGE);
        const rejectedContent = this.lastSentContent;
        this.lastSentContent = null;
        if (rejectedContent !== null && this.draft().trim().length === 0) {
          this.draft.set(rejectedContent);
        }
        break;
      }
    }
  }

  private applyMessageBatch(incoming: readonly ChatMessage[]): void {
    const stickToBottom = this.isNearBottom();
    const changed = this.addMessages(incoming);
    if (changed && stickToBottom) {
      this.scrollToBottomAfterRender();
    }
  }

  private addMessages(incoming: readonly ChatMessage[]): boolean {
    const byId = new Map<string, ChatMessage>();
    for (const message of this.messages()) byId.set(message.id, message);
    let changed = false;
    for (const message of incoming) {
      if (!byId.has(message.id)) {
        byId.set(message.id, message);
        changed = true;
      }
    }
    if (!changed) return false;
    this.messages.set([...byId.values()].sort(compareChatMessages));
    return true;
  }

  private sendDraft(): void {
    const content = this.draft().trim();
    if (content.length === 0) return;
    if (content.length > MAX_CHAT_CONTENT_LENGTH) {
      this.frameError.set(CHAT_CONTENT_TOO_LONG_MESSAGE);
      return;
    }
    if (this.connectionState() !== 'connected') return;
    if (this.socket.sendMessage(content)) {
      this.lastSentContent = content;
      this.draft.set('');
      this.frameError.set(null);
    } else {
      this.frameError.set(SEND_FAILED_MESSAGE);
    }
  }

  private isNearBottom(): boolean {
    const list = this.messagesList()?.nativeElement;
    if (!list) return true;
    return list.scrollHeight - list.scrollTop - list.clientHeight <= NEAR_BOTTOM_THRESHOLD_PX;
  }

  private scrollToBottomAfterRender(): void {
    afterNextRender(
      {
        write: () => {
          const list = this.messagesList()?.nativeElement;
          if (list) list.scrollTop = list.scrollHeight;
        },
      },
      { injector: this.injector },
    );
  }
}
