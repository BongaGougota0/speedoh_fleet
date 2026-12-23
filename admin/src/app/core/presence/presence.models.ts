import {
  ErrorFrame,
  OnlineUsersFrame,
  PresenceFrame,
  isErrorFrame,
  isOnlineUsersFrame,
  isPresenceFrame,
} from '../chat/chat.models';

export interface PresenceTicketResponse {
  ticket: string;
  expiresInSeconds: number;
}

export type PresenceServerFrame = OnlineUsersFrame | PresenceFrame | ErrorFrame;

export function parsePresenceFrame(raw: string): PresenceServerFrame | null {
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return null;
  }
  if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) return null;

  switch ((parsed as Record<string, unknown>)['type']) {
    case 'ONLINE_USERS':
      return isOnlineUsersFrame(parsed) ? parsed : null;
    case 'PRESENCE':
      return isPresenceFrame(parsed) ? parsed : null;
    case 'ERROR':
      return isErrorFrame(parsed) ? parsed : null;
    default:
      return null;
  }
}
