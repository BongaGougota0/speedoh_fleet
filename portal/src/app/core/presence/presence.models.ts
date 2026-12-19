import type {
  ErrorFrame,
  OnlineUsersFrame,
  PresenceEvent,
  PresenceFrame,
} from '../chat/chat.models';

export interface PresenceTicketResponse {
  ticket: string;
  expiresInSeconds: number;
}

export type PresenceServerFrame = OnlineUsersFrame | PresenceFrame | ErrorFrame;

type JsonObject = Record<string, unknown>;

function isJsonObject(value: unknown): value is JsonObject {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isStringArray(value: unknown): value is string[] {
  return Array.isArray(value) && value.every((item: unknown) => typeof item === 'string');
}

function isPresenceEvent(value: unknown): value is PresenceEvent {
  return value === 'ONLINE' || value === 'OFFLINE';
}

export function isPresenceServerFrame(value: unknown): value is PresenceServerFrame {
  if (!isJsonObject(value) || typeof value['type'] !== 'string') return false;
  switch (value['type']) {
    case 'ONLINE_USERS':
      return isStringArray(value['userIds']);
    case 'PRESENCE':
      return isPresenceEvent(value['event']) && typeof value['userId'] === 'string';
    case 'ERROR':
      return typeof value['code'] === 'string' && typeof value['message'] === 'string';
    default:
      return false;
  }
}

export function parsePresenceServerFrame(raw: string): PresenceServerFrame | null {
  try {
    const parsed: unknown = JSON.parse(raw);
    return isPresenceServerFrame(parsed) ? parsed : null;
  } catch {
    return null;
  }
}
