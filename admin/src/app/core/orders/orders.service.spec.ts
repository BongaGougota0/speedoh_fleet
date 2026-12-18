import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { CancelOrderRequest, OrderDetailResponse, UpdateOrderRequest } from './orders.models';
import { OrdersService } from './orders.service';

const ORDERS_URL = `${environment.apiBaseUrl}/api/orders`;

function orderDetail(overrides: Partial<OrderDetailResponse> = {}): OrderDetailResponse {
  return {
    id: 5,
    code: 'SH0005',
    customerName: 'Naledi Khumalo',
    customerEmail: 'naledi@example.co.za',
    customerPhone: '082 555 0101',
    status: 'successful',
    deliveryStatus: 'pending',
    driverId: 2,
    driverName: 'Lerato Mokoena',
    packageTypeId: 5,
    packageTypeName: 'Standard',
    paymentMethodName: 'PayFast',
    subTotal: 1200,
    discount: 50,
    deliveryFee: 150,
    commission: 50,
    total: 1350,
    pickupDate: '2026-02-01',
    pickupTime: '08:00:00',
    deliveryDate: '2026-02-01',
    deliveryTime: '14:00:00',
    weight: 12.5,
    width: 30,
    length: 40,
    height: 20,
    payer: true,
    note: 'Call on arrival',
    reason: null,
    createdAt: '2026-02-01T08:00:00',
    updatedAt: '2026-02-01T09:00:00',
    completedAt: null,
    pickupStop: null,
    deliveryStop: null,
    images: [],
    ...overrides,
  };
}

describe('OrdersService', () => {
  let service: OrdersService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(OrdersService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('loads an order detail with GET /api/orders/{id} including delivery and stop fields', () => {
    const response = orderDetail({
      deliveryStatus: 'completed',
      completedAt: '2026-02-02T14:30:00',
      pickupStop: {
        name: 'Naledi Khumalo',
        phone: '082 555 0101',
        address: '12 Long Street, Cape Town',
        note: 'Ring the bell',
      },
      deliveryStop: {
        name: 'James Naidoo',
        phone: '083 555 0102',
        address: '45 Main Road, Durban',
        note: null,
      },
      images: ['http://localhost:9000/uploads/orders/5/abc.jpg'],
    });
    let result: OrderDetailResponse | undefined;
    service.getOrder(5).subscribe((value) => {
      result = value;
    });

    const request = httpMock.expectOne(
      (req) => req.method === 'GET' && req.url === `${ORDERS_URL}/5`,
    );
    request.flush(response);

    expect(result).toEqual(response);
    expect(result?.deliveryStatus).toBe('completed');
    expect(result?.completedAt).toBe('2026-02-02T14:30:00');
    expect(result?.pickupStop?.name).toBe('Naledi Khumalo');
    expect(result?.deliveryStop?.address).toBe('45 Main Road, Durban');
    expect(result?.images).toEqual(['http://localhost:9000/uploads/orders/5/abc.jpg']);
  });

  it('updates an order with PUT /api/orders/{id} and the request body', () => {
    const payload: UpdateOrderRequest = {
      driverId: null,
      status: 'pending',
      note: 'Delivered to reception',
    };
    const response = orderDetail({
      driverId: null,
      driverName: null,
      status: 'pending',
      note: 'Delivered to reception',
    });
    let result: OrderDetailResponse | undefined;
    service.updateOrder(5, payload).subscribe((value) => {
      result = value;
    });

    const request = httpMock.expectOne(
      (req) => req.method === 'PUT' && req.url === `${ORDERS_URL}/5`,
    );
    expect(request.request.body).toEqual(payload);
    request.flush(response);

    expect(result).toEqual(response);
  });

  it('cancels an order with POST /api/orders/{id}/cancel and the request body', () => {
    const payload: CancelOrderRequest = { reason: 'Customer requested' };
    const response = orderDetail({
      status: 'cancelled',
      reason: 'Customer requested',
    });
    let result: OrderDetailResponse | undefined;
    service.cancelOrder(5, payload).subscribe((value) => {
      result = value;
    });

    const request = httpMock.expectOne(
      (req) => req.method === 'POST' && req.url === `${ORDERS_URL}/5/cancel`,
    );
    expect(request.request.body).toEqual(payload);
    request.flush(response);

    expect(result).toEqual(response);
  });
});
