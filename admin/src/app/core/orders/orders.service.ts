import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import {
  CancelOrderRequest,
  OrderDetailResponse,
  OrderPageResponse,
  OrderQuery,
  UpdateOrderRequest,
} from './orders.models';

@Injectable({ providedIn: 'root' })
export class OrdersService {
  private readonly http = inject(HttpClient);

  getOrders(query: OrderQuery): Observable<OrderPageResponse> {
    let params = new HttpParams().set('page', query.page).set('size', query.size);
    const search = query.search?.trim();
    if (search) params = params.set('search', search);
    return this.http.get<OrderPageResponse>(`${environment.apiBaseUrl}/api/orders`, {
      params,
    });
  }

  getOrder(id: number): Observable<OrderDetailResponse> {
    return this.http.get<OrderDetailResponse>(`${environment.apiBaseUrl}/api/orders/${id}`);
  }

  updateOrder(id: number, payload: UpdateOrderRequest): Observable<OrderDetailResponse> {
    return this.http.put<OrderDetailResponse>(
      `${environment.apiBaseUrl}/api/orders/${id}`,
      payload,
    );
  }

  cancelOrder(id: number, payload: CancelOrderRequest): Observable<OrderDetailResponse> {
    return this.http.post<OrderDetailResponse>(
      `${environment.apiBaseUrl}/api/orders/${id}/cancel`,
      payload,
    );
  }
}
