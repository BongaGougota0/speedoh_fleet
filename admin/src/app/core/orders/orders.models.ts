export interface OrderResponse {
  id: number;
  code: string;
  customerName: string;
  status: string;
  total: number;
  paymentMethodName: string | null;
  createdAt: string | null;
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
