import {
  CHAT_RECONNECT_BASE_DELAY_MS,
  CHAT_RECONNECT_JITTER,
  CHAT_RECONNECT_MAX_DELAY_MS,
} from './chat.models';

export function computeReconnectDelay(attempt: number, random: () => number = Math.random): number {
  const safeAttempt = Math.max(1, Math.floor(attempt));
  const base = Math.min(
    CHAT_RECONNECT_BASE_DELAY_MS * 2 ** (safeAttempt - 1),
    CHAT_RECONNECT_MAX_DELAY_MS,
  );
  const jitterFactor = 1 + (random() * 2 - 1) * CHAT_RECONNECT_JITTER;
  return Math.round(Math.max(0, Math.min(base * jitterFactor, CHAT_RECONNECT_MAX_DELAY_MS)));
}
