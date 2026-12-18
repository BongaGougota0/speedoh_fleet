import { ChangeDetectionStrategy, Component } from '@angular/core';
import { DashboardShell } from '../../shared/dashboard-shell/dashboard-shell';

interface ChatConversation {
  id: number;
  name: string;
  icon: string;
  snippet: string;
  time: string;
}

interface ChatMessage {
  id: number;
  direction: 'incoming' | 'outgoing';
  text: string;
  time: string;
}

@Component({
  selector: 'app-chat',
  imports: [DashboardShell],
  templateUrl: './chat.html',
  styleUrl: './chat.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Chat {
  protected readonly activeConversationId = 1;
  protected readonly conversations: readonly ChatConversation[] = [
    {
      id: 1,
      name: 'Naledi Khumalo',
      icon: 'fa-solid fa-user',
      snippet: 'Thanks, see you at the pickup point.',
      time: '09:42',
    },
    {
      id: 2,
      name: 'James Naidoo',
      icon: 'fa-solid fa-user',
      snippet: 'Can the driver call when he arrives?',
      time: 'Yesterday',
    },
    {
      id: 3,
      name: 'Dispatch team',
      icon: 'fa-solid fa-users',
      snippet: 'Truck GP 1234 is on route.',
      time: 'Mon',
    },
  ];
  protected readonly activeConversation = this.conversations[0];
  protected readonly messages: readonly ChatMessage[] = [
    {
      id: 1,
      direction: 'incoming',
      text: 'Hi Speedoh, is my delivery still on schedule?',
      time: '09:30',
    },
    {
      id: 2,
      direction: 'outgoing',
      text: 'Good morning Naledi. Yes, your driver is on the way.',
      time: '09:35',
    },
    {
      id: 3,
      direction: 'incoming',
      text: 'Great, thank you for confirming.',
      time: '09:38',
    },
    {
      id: 4,
      direction: 'outgoing',
      text: 'You are welcome. We will let you know once it arrives.',
      time: '09:40',
    },
  ];

  protected preventSubmit(event: Event): void {
    event.preventDefault();
  }
}
