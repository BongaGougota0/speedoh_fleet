export interface OrderResponse {
  id: number;
  code: string;
  customerName: string;
  status: string;
  total: number;
  paymentMethodName: string | null;
  createdAt: string | null;
  driverId: number | null;
  driverName: string | null;
}

export type OrderStatus = 'pending' | 'request' | 'review' | 'failed' | 'successful' | 'cancelled';

export type EditableOrderStatus = Exclude<OrderStatus, 'cancelled'>;

export type DeliveryStatus = 'pending' | 'completed';

export interface StopDetailResponse {
  name: string | null;
  phone: string | null;
  address: string | null;
  note: string | null;
}

export interface OrderDetailResponse {
  id: number;
  code: string;
  customerName: string | null;
  customerEmail: string | null;
  customerPhone: string | null;
  status: OrderStatus;
  deliveryStatus: DeliveryStatus;
  driverId: number | null;
  driverName: string | null;
  packageTypeId: number | null;
  packageTypeName: string | null;
  paymentMethodName: string | null;
  subTotal: number | null;
  discount: number | null;
  deliveryFee: number | null;
  commission: number | null;
  total: number | null;
  pickupDate: string | null;
  pickupTime: string | null;
  deliveryDate: string | null;
  deliveryTime: string | null;
  weight: number | null;
  width: number | null;
  length: number | null;
  height: number | null;
  payer: boolean;
  note: string | null;
  reason: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  completedAt: string | null;
  pickupStop: StopDetailResponse | null;
  deliveryStop: StopDetailResponse | null;
  images: string[];
}

export interface UpdateOrderRequest {
  driverId: number | null;
  status: EditableOrderStatus;
  note: string | null;
}

export interface CancelOrderRequest {
  reason: string | null;
}

export interface OrderPageResponse {
  content: OrderResponse[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface OrderQuery {
  search?: string;
  page: number;
  size: number;
}
