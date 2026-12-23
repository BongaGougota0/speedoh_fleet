export type AutomationStatusTone = 'success' | 'danger' | 'info' | 'neutral';

function normaliseStatus(status: string | null | undefined): string {
  return (status ?? '').trim().toLowerCase().replace(/[\s_-]+/g, ' ');
}

export function statusTone(status: string | null | undefined): AutomationStatusTone {
  switch (normaliseStatus(status)) {
    case 'completed':
      return 'success';
    case 'failed':
      return 'danger';
    case 'in progress':
    case 'running':
    case 'pending':
    case 'queued':
      return 'info';
    default:
      return 'neutral';
  }
}

export function statusLabel(status: string | null | undefined): string {
  const trimmed = (status ?? '').trim();
  return trimmed.length > 0 ? trimmed : '—';
}

export function isFailedStatus(status: string | null | undefined): boolean {
  return normaliseStatus(status) === 'failed';
}

export function orDash(value: string | null | undefined): string {
  const trimmed = (value ?? '').trim();
  return trimmed.length > 0 ? trimmed : '—';
}

export function parseJobId(raw: string | null | undefined): number | null {
  const trimmed = (raw ?? '').trim();
  if (!/^\d+$/.test(trimmed)) return null;
  const value = Number(trimmed);
  return Number.isSafeInteger(value) && value > 0 ? value : null;
}
