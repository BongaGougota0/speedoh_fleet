export const RECONNECT_BASE_DELAY_MS = 1_000;
export const RECONNECT_MAX_DELAY_MS = 30_000;
export const RECONNECT_JITTER = 0.2;

export function computeReconnectDelay(attempt: number, random: () => number = Math.random): number {
  const safeAttempt = Math.max(1, Math.floor(attempt));
  const base = Math.min(RECONNECT_BASE_DELAY_MS * 2 ** (safeAttempt - 1), RECONNECT_MAX_DELAY_MS);
  const jitterFactor = 1 + (random() * 2 - 1) * RECONNECT_JITTER;
  return Math.round(Math.max(0, Math.min(base * jitterFactor, RECONNECT_MAX_DELAY_MS)));
}
