import { DeliveryStatus, StopDetailResponse } from '../models/order-shared.models';

export interface PackageTypeResponse {
  id: number;
  name: string;
}

export interface DeliveryZoneResponse {
  id: number;
  name: string;
}

export interface CreateClientOrderRequest {
  packageTypeId: number;
  deliveryZoneId: number;
  weight: number;
  width: number | null;
  length: number | null;
  height: number | null;
  pickupDate: string;
  pickupTime: string;
  deliveryDate: string | null;
  deliveryTime: string | null;
  pickupContactName: string;
  pickupPhone: string;
  pickupAddress: string;
  pickupNote: string | null;
  deliveryContactName: string;
  deliveryPhone: string;
  deliveryAddress: string;
  deliveryNote: string | null;
  note: string | null;
}

export interface ClientOrderResponse {
  id: number;
  code: string;
  status: string;
  deliveryStatus: DeliveryStatus;
  total: number | null;
  packageTypeName: string | null;
  pickupDate: string;
  pickupTime: string;
  deliveryDate: string | null;
  deliveryTime: string | null;
  completedAt: string | null;
  createdAt: string | null;
}

export interface ClientOrderDetailResponse {
  id: number;
  code: string;
  status: string;
  deliveryStatus: DeliveryStatus;
  packageTypeId: number | null;
  packageTypeName: string | null;
  paymentMethodName: string | null;
  subTotal: number | null;
  discount: number | null;
  deliveryFee: number | null;
  total: number | null;
  pickupDate: string;
  pickupTime: string;
  deliveryDate: string | null;
  deliveryTime: string | null;
  weight: number | null;
  width: number | null;
  length: number | null;
  height: number | null;
  payer: boolean;
  note: string | null;
  pickupStop: StopDetailResponse | null;
  deliveryStop: StopDetailResponse | null;
  images: string[];
  completedAt: string | null;
  createdAt: string | null;
  updatedAt: string | null;
}
