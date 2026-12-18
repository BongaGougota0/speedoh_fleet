const STATUS_LABELS: Readonly<Record<string, string>> = {
  pending: 'Pending',
  request: 'Request',
  review: 'Review',
  failed: 'Failed',
  cancelled: 'Cancelled',
  successful: 'Successful',
};
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

export function formatOrderStatus(status: string | null | undefined): string {
  if (!status) return '—';
  return STATUS_LABELS[status] ?? status;
}

export function formatDeliveryStatus(status: string | null | undefined): string {
  if (!status) return '—';
  return status === 'pending' ? 'Pending' : status === 'completed' ? 'Completed' : status;
}

export function formatZar(amount: number | null | undefined): string {
  if (amount === null || amount === undefined || !Number.isFinite(amount)) return '—';
  const negative = amount < 0;
  const fixed = Math.abs(amount).toFixed(2);
  const [whole, decimals] = fixed.split('.');
  const grouped = whole.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  return `${negative ? '-' : ''}R ${grouped}.${decimals}`;
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) return '—';
  const match = /^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})/.exec(value);
  if (!match) return '—';
  const [, year, month, day, hourText, minute] = match;
  const monthName = MONTHS[Number(month) - 1];
  const hour24 = Number(hourText);
  if (!monthName || Number.isNaN(hour24)) return '—';
  const period = hour24 >= 12 ? 'pm' : 'am';
  const hour12 = hour24 % 12 === 0 ? 12 : hour24 % 12;
  return `${day} ${monthName} ${year} ${String(hour12).padStart(2, '0')}:${minute} ${period}`;
}

export function formatSchedule(
  date: string | null | undefined,
  time: string | null | undefined,
): string {
  if (!date || !time) return '—';
  return formatDateTime(`${date}T${time}`);
}
