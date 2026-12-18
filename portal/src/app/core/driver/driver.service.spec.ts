import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import {
  DriverLocationRequest,
  DriverLocationResponse,
  DriverOrderResponse,
} from './driver.models';
import { DriverService } from './driver.service';

const BASE_URL = `${environment.apiBaseUrl}/api/driver`;

function driverOrder(overrides: Partial<DriverOrderResponse> = {}): DriverOrderResponse {
  return {
    id: 1,
    code: 'SH0001',
    customerName: 'Naledi Khumalo',
    customerPhone: '082 555 0101',
    status: 'pending',
    deliveryStatus: 'pending',
    paymentMethodName: 'Cash on Delivery',
    packageTypeName: 'Standard',
    total: 113,
    weight: 5.5,
    pickupDate: '2026-12-20',
    pickupTime: '08:00',
    deliveryDate: '2026-12-20',
    deliveryTime: '14:00',
    note: null,
    pickupStop: null,
    deliveryStop: null,
    images: [],
    completedAt: null,
    createdAt: '2026-12-18T09:00:00',
    ...overrides,
  };
}

describe('DriverService', () => {
  let service: DriverService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(DriverService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('loads assigned orders with GET /api/driver/orders', () => {
    const response = [driverOrder()];
    let result: DriverOrderResponse[] | undefined;
    service.getOrders().subscribe((value) => (result = value));

    const request = httpMock.expectOne(`${BASE_URL}/orders`);
    expect(request.request.method).toBe('GET');
    request.flush(response);

    expect(result).toEqual(response);
  });

  it('completes an order with POST /api/driver/orders/{id}/complete', () => {
    const response = driverOrder({ deliveryStatus: 'completed', completedAt: '2026-12-20T14:15:00' });
    let result: DriverOrderResponse | undefined;
    service.completeOrder(1).subscribe((value) => (result = value));

    const request = httpMock.expectOne(`${BASE_URL}/orders/1/complete`);
    expect(request.request.method).toBe('POST');
    request.flush(response);

    expect(result).toEqual(response);
  });

  it('updates the driver location with PUT /api/driver/location', () => {
    const payload: DriverLocationRequest = { latitude: -33.8688, longitude: 151.2093 };
    const response: DriverLocationResponse = {
      driverId: 7,
      latitude: -33.8688,
      longitude: 151.2093,
      updatedAt: '2026-12-18T09:00:00',
    };
    let result: DriverLocationResponse | undefined;
    service.updateLocation(payload).subscribe((value) => (result = value));

    const request = httpMock.expectOne(`${BASE_URL}/location`);
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual(payload);
    request.flush(response);

    expect(result).toEqual(response);
  });

  it('deletes the driver location with DELETE /api/driver/location handling 204', () => {
    let completed = false;
    service.deleteLocation().subscribe({
      next: () => (completed = true),
      complete: () => (completed = true),
    });

    const request = httpMock.expectOne(`${BASE_URL}/location`);
    expect(request.request.method).toBe('DELETE');
    request.flush(null, { status: 204, statusText: 'No Content' });

    expect(completed).toBe(true);
  });

  it('propagates errors from the API', () => {
    let receivedError: unknown;
    service.completeOrder(5).subscribe({ error: (error) => (receivedError = error) });

    httpMock
      .expectOne(`${BASE_URL}/orders/5/complete`)
      .flush(
        { title: 'Conflict', status: 409, detail: 'Order is already completed' },
        { status: 409, statusText: 'Conflict' },
      );

    expect(receivedError).toBeTruthy();
  });
});
