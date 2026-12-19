export const CHAT_ROOM_PATTERN = /^[a-zA-Z0-9_-]{1,64}$/;
export const MAX_CHAT_CONTENT_LENGTH = 2_000;
export const CHAT_CONTENT_TOO_LONG_MESSAGE = 'Message exceeds 2000 characters';

export type ChatRole = 'admin' | 'driver';

export interface ChatCounterpart {
  userId: number;
  name: string;
  role: ChatRole;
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

export interface ChatMessage {
  id: string;
  roomId: string;
  senderId: string;
  content: string;
  sentAt: string;
}

export type PresenceEvent = 'ONLINE' | 'OFFLINE';

export interface OnlineUsersFrame {
  type: 'ONLINE_USERS';
  userIds: string[];
}

export interface HistoryFrame {
  type: 'HISTORY';
  messages: ChatMessage[];
}

export interface IncomingMessageFrame {
  type: 'MESSAGE';
  message: ChatMessage;
}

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
  OnlineUsersFrame | HistoryFrame | IncomingMessageFrame | PresenceFrame | ErrorFrame;

export interface OutgoingMessageFrame {
  type: 'MESSAGE';
  content: string;
}

export interface PingFrame {
  type: 'PING';
}

export type ClientFrame = OutgoingMessageFrame | PingFrame;

export interface TicketRequest {
  roomId: string;
}

export interface TicketResponse {
  ticket: string;
  roomId: string;
  expiresInSeconds: number;
}

type JsonObject = Record<string, unknown>;

function isJsonObject(value: unknown): value is JsonObject {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isStringArray(value: unknown): value is string[] {
  return Array.isArray(value) && value.every((item: unknown) => typeof item === 'string');
}

function isChatMessageArray(value: unknown): value is ChatMessage[] {
  return Array.isArray(value) && value.every((item: unknown) => isChatMessage(item));
}

export function isChatMessage(value: unknown): value is ChatMessage {
  if (!isJsonObject(value)) return false;
  return (
    typeof value['id'] === 'string' &&
    typeof value['roomId'] === 'string' &&
    typeof value['senderId'] === 'string' &&
    typeof value['content'] === 'string' &&
    typeof value['sentAt'] === 'string'
  );
}

export function isServerFrame(value: unknown): value is ServerFrame {
  if (!isJsonObject(value) || typeof value['type'] !== 'string') return false;
  switch (value['type']) {
    case 'ONLINE_USERS':
      return isStringArray(value['userIds']);
    case 'HISTORY':
      return isChatMessageArray(value['messages']);
    case 'MESSAGE':
      return isChatMessage(value['message']);
    case 'PRESENCE':
      return (
        (value['event'] === 'ONLINE' || value['event'] === 'OFFLINE') &&
        typeof value['userId'] === 'string'
      );
    case 'ERROR':
      return typeof value['code'] === 'string' && typeof value['message'] === 'string';
    default:
      return false;
  }
}

export function parseServerFrame(raw: string): ServerFrame | null {
  try {
    const parsed: unknown = JSON.parse(raw);
    return isServerFrame(parsed) ? parsed : null;
  } catch {
    return null;
  }
}

export function isValidChatRoom(roomId: string): boolean {
  return CHAT_ROOM_PATTERN.test(roomId);
}

export function compareChatMessages(first: ChatMessage, second: ChatMessage): number {
  const firstTime = Date.parse(first.sentAt);
  const secondTime = Date.parse(second.sentAt);
  const firstValue = Number.isFinite(firstTime) ? firstTime : 0;
  const secondValue = Number.isFinite(secondTime) ? secondTime : 0;
  if (firstValue !== secondValue) return firstValue - secondValue;
  if (first.id < second.id) return -1;
  if (first.id > second.id) return 1;
  return 0;
}
