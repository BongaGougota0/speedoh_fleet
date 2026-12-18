import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import {
  ClientOrderDetailResponse,
  ClientOrderResponse,
  CreateClientOrderRequest,
} from './client-orders.models';
import { ClientOrdersService } from './client-orders.service';

const BASE_URL = `${environment.apiBaseUrl}/api/client`;

function order(overrides: Partial<ClientOrderResponse> = {}): ClientOrderResponse {
  return {
    id: 1,
    code: 'SH0006',
    status: 'pending',
    deliveryStatus: 'pending',
    total: 113,
    packageTypeName: 'Standard',
    pickupDate: '2026-12-20',
    pickupTime: '08:00',
    deliveryDate: '2026-12-20',
    deliveryTime: '14:00',
    completedAt: null,
    createdAt: '2026-12-18T09:00:00',
    ...overrides,
  };
}

function orderDetail(
  overrides: Partial<ClientOrderDetailResponse> = {},
): ClientOrderDetailResponse {
  return {
    id: 6,
    code: 'SH0006',
    status: 'pending',
    deliveryStatus: 'pending',
    packageTypeId: 2,
    packageTypeName: 'Standard',
    paymentMethodName: 'Cash on Delivery',
    subTotal: 103,
    discount: 0,
    deliveryFee: 10,
    total: 113,
    pickupDate: '2026-12-20',
    pickupTime: '08:00',
    deliveryDate: '2026-12-20',
    deliveryTime: '14:00',
    weight: 5.5,
    width: null,
    length: null,
    height: null,
    payer: true,
    note: null,
    pickupStop: {
      name: 'Pickup Person',
      phone: '082 555 0101',
      address: '1 Main Road',
      note: null,
    },
    deliveryStop: {
      name: 'Delivery Person',
      phone: '082 555 0102',
      address: '2 Side Road',
      note: 'Call on arrival',
    },
    images: [],
    completedAt: null,
    createdAt: '2026-12-18T09:00:00',
    updatedAt: '2026-12-18T09:00:00',
    ...overrides,
  };
}

function requestPayload(): CreateClientOrderRequest {
  return {
    packageTypeId: 2,
    deliveryZoneId: 1,
    weight: 5.5,
    width: null,
    length: null,
    height: null,
    pickupDate: '2026-12-20',
    pickupTime: '08:00',
    deliveryDate: null,
    deliveryTime: null,
    pickupContactName: 'Pickup Person',
    pickupPhone: '082 555 0101',
    pickupAddress: '1 Main Road',
    pickupNote: null,
    deliveryContactName: 'Delivery Person',
    deliveryPhone: '082 555 0102',
    deliveryAddress: '2 Side Road',
    deliveryNote: null,
    note: null,
  };
}

describe('ClientOrdersService', () => {
  let service: ClientOrdersService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(ClientOrdersService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('loads history with GET /api/client/orders', () => {
    const response = [order()];
    let result: ClientOrderResponse[] | undefined;
    service.getOrders().subscribe((value) => (result = value));

    const request = httpMock.expectOne(`${BASE_URL}/orders`);
    expect(request.request.method).toBe('GET');
    request.flush(response);

    expect(result).toEqual(response);
  });

  it('loads an order detail with GET /api/client/orders/{id}', () => {
    const response = orderDetail();
    let result: ClientOrderDetailResponse | undefined;
    service.getOrder(6).subscribe((value) => (result = value));

    const request = httpMock.expectOne(`${BASE_URL}/orders/6`);
    expect(request.request.method).toBe('GET');
    request.flush(response);

    expect(result).toEqual(response);
  });

  it('loads package types with GET /api/client/package-types', () => {
    const response = [{ id: 1, name: 'Document' }];
    let result: unknown;
    service.getPackageTypes().subscribe((value) => (result = value));

    const request = httpMock.expectOne(`${BASE_URL}/package-types`);
    expect(request.request.method).toBe('GET');
    request.flush(response);

    expect(result).toEqual(response);
  });

  it('loads delivery zones with GET /api/client/delivery-zones', () => {
    const response = [{ id: 1, name: 'Central' }];
    let result: unknown;
    service.getDeliveryZones().subscribe((value) => (result = value));

    const request = httpMock.expectOne(`${BASE_URL}/delivery-zones`);
    expect(request.request.method).toBe('GET');
    request.flush(response);

    expect(result).toEqual(response);
  });

  it('creates an order as multipart FormData with the order JSON blob and image files', async () => {
    const response = orderDetail();
    const payload = requestPayload();
    const first = new File(['one'], 'one.jpg', { type: 'image/jpeg' });
    const second = new File(['two'], 'two.png', { type: 'image/png' });
    let result: ClientOrderDetailResponse | undefined;

    service.createOrder(payload, [first, second]).subscribe((value) => (result = value));

    const request = httpMock.expectOne(`${BASE_URL}/orders`);
    expect(request.request.method).toBe('POST');
    const body = request.request.body as FormData;
    expect(body).toBeInstanceOf(FormData);
    expect(request.request.headers.has('Content-Type')).toBe(false);
    const orderPart = body.get('order') as Blob;
    expect(orderPart).toBeInstanceOf(Blob);
    expect(orderPart.type).toBe('application/json');
    const parsed = JSON.parse(await orderPart.text()) as CreateClientOrderRequest;
    expect(parsed).toEqual(payload);
    const imageParts = body.getAll('images');
    expect(imageParts).toHaveLength(2);
    expect(imageParts.map((part) => (part as File).name)).toEqual(['one.jpg', 'two.png']);
    request.flush(response);

    expect(result).toEqual(response);
  });

  it('creates an order with no images', async () => {
    const response = orderDetail();
    const payload = requestPayload();
    service.createOrder(payload, []).subscribe();

    const request = httpMock.expectOne(`${BASE_URL}/orders`);
    const body = request.request.body as FormData;
    expect(body.getAll('images')).toEqual([]);
    const orderPart = body.get('order') as Blob;
    expect(JSON.parse(await orderPart.text())).toEqual(payload);
    request.flush(response);
  });

  it('propagates errors from the API', () => {
    let receivedError: unknown;
    service.getOrders().subscribe({ error: (error) => (receivedError = error) });

    httpMock
      .expectOne(`${BASE_URL}/orders`)
      .flush(
        { title: 'Conflict', status: 409, detail: 'Boom' },
        { status: 409, statusText: 'Conflict' },
      );

    expect(receivedError).toBeTruthy();
  });
});
