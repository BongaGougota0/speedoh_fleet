import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import {
  ClientOrderDetailResponse,
  ClientOrderResponse,
  CreateClientOrderRequest,
  DeliveryZoneResponse,
  PackageTypeResponse,
} from './client-orders.models';

@Injectable({ providedIn: 'root' })
export class ClientOrdersService {
  private readonly http = inject(HttpClient);

  getOrders(): Observable<ClientOrderResponse[]> {
    return this.http.get<ClientOrderResponse[]>(`${environment.apiBaseUrl}/api/client/orders`);
  }

  getOrder(id: number): Observable<ClientOrderDetailResponse> {
    return this.http.get<ClientOrderDetailResponse>(
      `${environment.apiBaseUrl}/api/client/orders/${id}`,
    );
  }

  getPackageTypes(): Observable<PackageTypeResponse[]> {
    return this.http.get<PackageTypeResponse[]>(
      `${environment.apiBaseUrl}/api/client/package-types`,
    );
  }

  getDeliveryZones(): Observable<DeliveryZoneResponse[]> {
    return this.http.get<DeliveryZoneResponse[]>(
      `${environment.apiBaseUrl}/api/client/delivery-zones`,
    );
  }

  createOrder(
    request: CreateClientOrderRequest,
    images: readonly File[],
  ): Observable<ClientOrderDetailResponse> {
    const formData = new FormData();
    formData.append('order', new Blob([JSON.stringify(request)], { type: 'application/json' }));
    for (const image of images) {
      formData.append('images', image, image.name);
    }
    return this.http.post<ClientOrderDetailResponse>(
      `${environment.apiBaseUrl}/api/client/orders`,
      formData,
    );
  }
}
