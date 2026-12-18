import { DeliveryStatus, StopDetailResponse } from '../models/order-shared.models';

export interface DriverOrderResponse {
  id: number;
  code: string;
  customerName: string | null;
  customerPhone: string | null;
  status: string;
  deliveryStatus: DeliveryStatus;
  paymentMethodName: string | null;
  packageTypeName: string | null;
  total: number | null;
  weight: number | null;
  pickupDate: string | null;
  pickupTime: string | null;
  deliveryDate: string | null;
  deliveryTime: string | null;
  note: string | null;
  pickupStop: StopDetailResponse | null;
  deliveryStop: StopDetailResponse | null;
  images: string[];
  completedAt: string | null;
  createdAt: string | null;
}

export interface DriverLocationRequest {
  latitude: number;
  longitude: number;
}

export interface DriverLocationResponse {
  driverId: number;
  latitude: number;
  longitude: number;
  updatedAt: string | null;
}
