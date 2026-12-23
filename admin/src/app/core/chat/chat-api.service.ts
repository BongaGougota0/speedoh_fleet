import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import {
  ChatRoomResponse,
  ConversationResponse,
  CreateChatRoomRequest,
} from './chat.models';

@Injectable({ providedIn: 'root' })
export class ChatApiService {
  private readonly http = inject(HttpClient);

  getConversations(): Observable<ConversationResponse[]> {
    return this.http.get<ConversationResponse[]>(
      `${environment.apiBaseUrl}/api/chat/conversations`,
    );
  }

  createRoom(orderId: number): Observable<ChatRoomResponse> {
    const body: CreateChatRoomRequest = { orderId };
    return this.http.post<ChatRoomResponse>(`${environment.apiBaseUrl}/api/chat/rooms`, body);
  }
}
