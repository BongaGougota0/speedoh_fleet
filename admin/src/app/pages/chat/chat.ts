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
import { ActivatedRoute } from '@angular/router';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';
import { AuthService } from '../../core/auth/auth.service';
import { ChatSocketService } from '../../core/chat/chat-socket.service';
import {
  CHAT_MAX_MESSAGE_LENGTH,
  CHAT_MESSAGE_TOO_LONG_MESSAGE,
  CHAT_SEND_FAILED_MESSAGE,
  ChatMessage,
  DEFAULT_CHAT_ROOM,
  ErrorFrame,
  PresenceFrame,
} from '../../core/chat/chat.models';

interface MessageView {
  id: string;
  content: string;
  time: string;
  outgoing: boolean;
}

interface OnlineUserView {
  id: string;
  label: string;
  status: string;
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

function formatLocalTime(sentAt: string): string {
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
  private readonly auth = inject(AuthService);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly messagesContainer = viewChild<ElementRef<HTMLDivElement>>('messagesContainer');

  private readonly messageMap = new Map<string, ChatMessage>();
  private readonly onlineUsersSet = new Set<string>();
  private pendingScroll = false;
  private lastRoom: string | null = null;
  private lastSentContent: string | null = null;

  protected readonly connectionState = this.socketService.connectionState;
  protected readonly roomError = this.socketService.roomError;
  protected readonly room = signal(DEFAULT_CHAT_ROOM);
  protected readonly messages = signal<readonly ChatMessage[]>([]);
  protected readonly onlineUsers = signal<readonly string[]>([]);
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

  protected readonly onlineUserViews = computed<readonly OnlineUserView[]>(() => {
    const currentUserId = this.currentUserId();
    return this.onlineUsers().map((userId) => ({
      id: userId,
      label: `User ${userId}`,
      status: userId === currentUserId ? 'You' : 'Online',
    }));
  });

  protected readonly sendDisabled = computed(
    () => this.connectionState() !== 'connected' || this.draft().trim().length === 0,
  );

  constructor() {
    this.socketService.onlineUsers$
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((frame) => this.replaceOnlineUsers(frame.userIds));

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

    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const roomId = params.get('room') ?? DEFAULT_CHAT_ROOM;
      if (roomId === this.lastRoom) return;
      this.lastRoom = roomId;
      this.startRoom(roomId);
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

  private startRoom(roomId: string): void {
    this.room.set(roomId);
    this.messageMap.clear();
    this.messages.set([]);
    this.onlineUsersSet.clear();
    this.onlineUsers.set([]);
    this.draft.set('');
    this.composerError.set(null);
    this.lastSentContent = null;
    this.pendingScroll = false;
    this.socketService.connect(roomId);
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

  private replaceOnlineUsers(userIds: readonly string[]): void {
    this.onlineUsersSet.clear();
    for (const userId of userIds) this.onlineUsersSet.add(userId);
    this.syncOnlineUsers();
  }

  private applyPresence(frame: PresenceFrame): void {
    if (frame.event === 'ONLINE') {
      this.onlineUsersSet.add(frame.userId);
    } else {
      this.onlineUsersSet.delete(frame.userId);
    }
    this.syncOnlineUsers();
  }

  private syncOnlineUsers(): void {
    this.onlineUsers.set(
      Array.from(this.onlineUsersSet).sort((a, b) =>
        a.localeCompare(b, undefined, { numeric: true }),
      ),
    );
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
