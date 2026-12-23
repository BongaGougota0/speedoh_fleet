export const CHAT_ROOM_PATTERN = /^[a-zA-Z0-9_-]{1,64}$/;
export const CHAT_MAX_MESSAGE_LENGTH = 2000;
export const CHAT_HEARTBEAT_INTERVAL_MS = 30_000;
export const CHAT_RECONNECT_BASE_DELAY_MS = 1_000;
export const CHAT_RECONNECT_MAX_DELAY_MS = 30_000;
export const CHAT_RECONNECT_JITTER = 0.2;
export const CHAT_MAX_RECONNECT_ATTEMPTS = 5;
export const CHAT_INVALID_ROOM_MESSAGE = 'Invalid or missing room.';
export const CHAT_ROOM_UNAVAILABLE_MESSAGE = 'Chat room is no longer available';
export const CHAT_MESSAGE_TOO_LONG_MESSAGE = 'Message exceeds 2000 characters';
export const CHAT_SEND_FAILED_MESSAGE = 'Message could not be sent';

export type ConnectionState = 'connecting' | 'connected' | 'reconnecting' | 'offline' | 'error';

export interface ChatMessage {
  id: string;
  roomId: string;
  senderId: string;
  content: string;
  sentAt: string;
}

export interface ChatTicketRequest {
  roomId: string;
}

export interface ChatTicketResponse {
  ticket: string;
  roomId: string;
  expiresInSeconds: number;
}

export interface ChatCounterpart {
  userId: number;
  name: string;
  role: 'admin' | 'driver';
}

export interface ChatRoomResponse {
  roomId: string;
  orderId: number;
  orderCode: string;
  counterpart: ChatCounterpart;
  counterpartOnline: boolean;
  createdAt: string;
}

export interface ConversationResponse {
  roomId: string;
  orderId: number;
  orderCode: string;
  orderStatus: string;
  deliveryStatus: string;
  counterpart: ChatCounterpart;
  lastMessagePreview: string | null;
  lastMessageAt: string | null;
  counterpartOnline: boolean;
  createdAt: string;
}

export interface CreateChatRoomRequest {
  orderId: number;
}

export interface ClientMessageFrame {
  type: 'MESSAGE';
  content: string;
}

export interface ClientPingFrame {
  type: 'PING';
}

export type ClientFrame = ClientMessageFrame | ClientPingFrame;

export interface OnlineUsersFrame {
  type: 'ONLINE_USERS';
  userIds: string[];
}

export interface HistoryFrame {
  type: 'HISTORY';
  messages: ChatMessage[];
}

export interface ServerMessageFrame {
  type: 'MESSAGE';
  message: ChatMessage;
}

export type PresenceEvent = 'ONLINE' | 'OFFLINE';

export interface PresenceFrame {
  type: 'PRESENCE';
  event: PresenceEvent;
  userId: string;
}

export interface ErrorFrame {
  type: 'ERROR';
  code: string;
  message: string;
}

export type ServerFrame =
  OnlineUsersFrame | HistoryFrame | ServerMessageFrame | PresenceFrame | ErrorFrame;

export function isValidChatRoomId(roomId: string): boolean {
  return CHAT_ROOM_PATTERN.test(roomId);
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function isChatMessage(value: unknown): value is ChatMessage {
  if (!isRecord(value)) return false;
  return (
    typeof value['id'] === 'string' &&
    value['id'].length > 0 &&
    typeof value['roomId'] === 'string' &&
    typeof value['senderId'] === 'string' &&
    value['senderId'].length > 0 &&
    typeof value['content'] === 'string' &&
    typeof value['sentAt'] === 'string' &&
    value['sentAt'].length > 0
  );
}

export function isOnlineUsersFrame(value: unknown): value is OnlineUsersFrame {
  if (!isRecord(value) || value['type'] !== 'ONLINE_USERS') return false;
  const userIds = value['userIds'];
  return Array.isArray(userIds) && userIds.every((id): id is string => typeof id === 'string');
}

export function isHistoryFrame(value: unknown): value is HistoryFrame {
  if (!isRecord(value) || value['type'] !== 'HISTORY') return false;
  const messages = value['messages'];
  return Array.isArray(messages) && messages.every(isChatMessage);
}

export function isServerMessageFrame(value: unknown): value is ServerMessageFrame {
  if (!isRecord(value) || value['type'] !== 'MESSAGE') return false;
  return isChatMessage(value['message']);
}

export function isPresenceFrame(value: unknown): value is PresenceFrame {
  if (!isRecord(value) || value['type'] !== 'PRESENCE') return false;
  const event = value['event'];
  return (event === 'ONLINE' || event === 'OFFLINE') && typeof value['userId'] === 'string';
}

export function isErrorFrame(value: unknown): value is ErrorFrame {
  if (!isRecord(value) || value['type'] !== 'ERROR') return false;
  return typeof value['code'] === 'string' && typeof value['message'] === 'string';
}

export function parseServerFrame(raw: string): ServerFrame | null {
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!isRecord(parsed)) return null;

  switch (parsed['type']) {
    case 'ONLINE_USERS':
      return isOnlineUsersFrame(parsed) ? parsed : null;
    case 'HISTORY':
      return isHistoryFrame(parsed) ? parsed : null;
    case 'MESSAGE':
      return isServerMessageFrame(parsed) ? parsed : null;
    case 'PRESENCE':
      return isPresenceFrame(parsed) ? parsed : null;
    case 'ERROR':
      return isErrorFrame(parsed) ? parsed : null;
    default:
      return null;
  }
}

export function readFrameType(raw: string): string | null {
  try {
    const parsed: unknown = JSON.parse(raw);
    if (isRecord(parsed) && typeof parsed['type'] === 'string') {
      return parsed['type'];
    }
  } catch {
    // Malformed JSON has no readable frame type.
  }
  return null;
}
