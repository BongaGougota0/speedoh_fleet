export type DeliveryStatus = 'pending' | 'completed';

export interface StopDetailResponse {
  name: string | null;
  phone: string | null;
  address: string | null;
  note: string | null;
}
