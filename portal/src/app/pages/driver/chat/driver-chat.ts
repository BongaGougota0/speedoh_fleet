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
import { ActivatedRoute } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { ChatSocketService } from '../../../core/chat/chat-socket.service';
import {
  CHAT_CONTENT_TOO_LONG_MESSAGE,
  ChatMessage,
  DEFAULT_CHAT_ROOM,
  MAX_CHAT_CONTENT_LENGTH,
  PresenceFrame,
  ServerFrame,
  compareChatMessages,
} from '../../../core/chat/chat.models';

export const ROOM_ERROR_MESSAGE = 'This chat room is invalid or unavailable.';
const SEND_FAILED_MESSAGE = 'Message could not be sent';
const NEAR_BOTTOM_THRESHOLD_PX = 64;

interface ChatMessageView extends ChatMessage {
  outgoing: boolean;
  time: string;
}

function formatChatTime(sentAt: string): string {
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
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);

  protected readonly roomId = signal(DEFAULT_CHAT_ROOM);
  protected readonly connectionState = this.socket.connectionState;
  protected readonly messages = signal<ChatMessage[]>([]);
  protected readonly onlineUserIds = signal<string[]>([]);
  protected readonly draft = signal('');
  protected readonly frameError = signal<string | null>(null);

  private readonly messagesList = viewChild<ElementRef<HTMLElement>>('messagesList');
  private readonly currentUserId = computed(() => {
    const user = this.auth.user();
    return user ? String(user.id) : '';
  });
  private readonly currentUserName = computed(() => this.auth.user()?.name?.trim() ?? '');
  private activeRoom: string | null = null;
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
      const room = params.get('room') ?? DEFAULT_CHAT_ROOM;
      this.enterRoom(room);
    });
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

  protected userLabel(userId: string): string {
    return `User ${userId}`;
  }

  protected userStatus(userId: string): string {
    if (userId !== this.currentUserId()) return 'Online';
    return this.currentUserName() || 'You';
  }

  private enterRoom(room: string): void {
    if (this.activeRoom === room) return;
    this.activeRoom = room;
    this.roomId.set(room);
    this.messages.set([]);
    this.onlineUserIds.set([]);
    this.frameError.set(null);
    this.lastSentContent = null;
    this.socket.connect(room);
  }

  private handleFrame(frame: ServerFrame): void {
    switch (frame.type) {
      case 'ONLINE_USERS':
        this.onlineUserIds.set(Array.from(new Set(frame.userIds)));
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
        this.applyPresence(frame);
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

  private applyPresence(frame: PresenceFrame): void {
    this.onlineUserIds.update((ids) => {
      if (frame.event === 'ONLINE') {
        return ids.includes(frame.userId) ? ids : [...ids, frame.userId];
      }
      return ids.includes(frame.userId) ? ids.filter((id) => id !== frame.userId) : ids;
    });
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
