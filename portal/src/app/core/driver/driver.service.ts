import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import {
  DriverLocationRequest,
  DriverLocationResponse,
  DriverOrderResponse,
} from './driver.models';

@Injectable({ providedIn: 'root' })
export class DriverService {
  private readonly http = inject(HttpClient);

  getOrders(): Observable<DriverOrderResponse[]> {
    return this.http.get<DriverOrderResponse[]>(`${environment.apiBaseUrl}/api/driver/orders`);
  }

  completeOrder(id: number): Observable<DriverOrderResponse> {
    return this.http.post<DriverOrderResponse>(
      `${environment.apiBaseUrl}/api/driver/orders/${id}/complete`,
      null,
    );
  }

  updateLocation(payload: DriverLocationRequest): Observable<DriverLocationResponse> {
    return this.http.put<DriverLocationResponse>(
      `${environment.apiBaseUrl}/api/driver/location`,
      payload,
    );
  }

  deleteLocation(): Observable<void> {
    return this.http.delete<void>(`${environment.apiBaseUrl}/api/driver/location`);
  }
}
