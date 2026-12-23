import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import {
  ClientOrderDetailResponse,
  ClientOrderResponse,
} from '../../../core/client/client-orders.models';
import { ClientOrders } from './client-orders';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const ORDERS_URL = `${environment.apiBaseUrl}/api/client/orders`;

function clientOrder(overrides: Partial<ClientOrderResponse> = {}): ClientOrderResponse {
  return {
    id: 6,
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

function clientDetail(
  overrides: Partial<ClientOrderDetailResponse> = {},
): ClientOrderDetailResponse {
  return {
    id: 6,
    code: 'SH0006',
    status: 'pending',
    deliveryStatus: 'completed',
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
    width: 30,
    length: 40,
    height: 20,
    payer: true,
    note: 'Call on arrival',
    pickupStop: {
      name: 'Pickup Person',
      phone: '082 555 0101',
      address: '1 Main Road',
      note: 'Ring bell',
    },
    deliveryStop: {
      name: 'Delivery Person',
      phone: '082 555 0102',
      address: '2 Side Road',
      note: 'Reception',
    },
    images: [
      'http://localhost:9000/uploads/orders/6/a.jpg',
      'http://localhost:9000/uploads/orders/6/b.jpg',
    ],
    completedAt: '2026-12-20T14:15:00',
    createdAt: '2026-12-18T09:00:00',
    updatedAt: '2026-12-20T14:15:00',
    ...overrides,
  };
}

describe('ClientOrders', () => {
  let fixture: ComponentFixture<ClientOrders>;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: typeof Swal.fire;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [ClientOrders],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fire = vi.mocked(Swal.fire);
    fixture = TestBed.createComponent(ClientOrders);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  const ordersRequest = () =>
    httpMock.expectOne((request) => request.method === 'GET' && request.url === ORDERS_URL);

  const detailUrl = (id: number): string => `${ORDERS_URL}/${id}`;

  const detailModal = (): HTMLDialogElement =>
    root.querySelector('#order-detail-modal') as HTMLDialogElement;

  const stubDialog = () => {
    const showModal = vi.fn();
    const close = vi.fn();
    detailModal().showModal = showModal;
    detailModal().close = close;
    return { showModal, close };
  };

  const normalizedText = (element: Element | null | undefined): string =>
    (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

  const detailValue = (label: string): string => {
    const item = Array.from(detailModal().querySelectorAll('.detail-item')).find(
      (element) => (element.querySelector('dt')?.textContent ?? '').trim() === label,
    );
    return (item?.querySelector('dd')?.textContent ?? '').trim();
  };

  const viewButton = (code: string): HTMLButtonElement =>
    root.querySelector<HTMLButtonElement>(
      `button[aria-label="View order ${code}"]`,
    ) as HTMLButtonElement;

  it('shows a screen-reader-visible loading skeleton then renders history rows with formatting', () => {
    const status = root.querySelector('.table-wrap[role="status"]');
    expect(status?.getAttribute('aria-live')).toBe('polite');
    expect(status?.getAttribute('aria-busy')).toBe('true');
    expect(status?.textContent).toContain('Loading orders…');
    expect(root.querySelectorAll('tbody tr')).toHaveLength(5);

    ordersRequest().flush([
      clientOrder(),
      clientOrder({
        id: 5,
        code: 'SH0005',
        status: 'successful',
        deliveryStatus: 'completed',
        total: 1350,
        packageTypeName: null,
        deliveryDate: null,
        deliveryTime: null,
        completedAt: '2026-12-19T10:00:00',
        createdAt: '2026-12-17T10:30:00',
      }),
    ]);
    fixture.detectChanges();

    expect(root.querySelector('[role="status"]')).toBeNull();
    const headers = Array.from(root.querySelectorAll('thead th')).map((th) =>
      (th.textContent ?? '').trim(),
    );
    expect(headers).toEqual([
      'Code',
      'Package',
      'Pickup',
      'Delivery',
      'Payment status',
      'Delivery status',
      'Total',
      'Created',
      'View',
    ]);
    const rows = Array.from(root.querySelectorAll<HTMLTableRowElement>('tbody tr'));
    expect(rows).toHaveLength(2);
    const first = Array.from(rows[0].querySelectorAll('td')).map(normalizedText);
    expect(first[0]).toBe('SH0006');
    expect(first[1]).toBe('Standard');
    expect(first[2]).toBe('20 Dec 2026 08:00 am');
    expect(first[3]).toBe('20 Dec 2026 02:00 pm');
    expect(first[4]).toBe('Pending');
    expect(first[5]).toBe('Pending');
    const firstBadge = rows[0].querySelector('td .badge');
    expect(firstBadge?.classList.contains('badge-pending')).toBe(true);
    expect(firstBadge?.classList.contains('badge-completed')).toBe(false);
    expect(first[6]).toBe('R 113.00');
    expect(first[7]).toBe('18 Dec 2026 09:00 am');
    expect(
      rows[0].querySelector('td:last-child button[aria-label="View order SH0006"]'),
    ).not.toBeNull();
    expect(viewButton('SH0006')).not.toBeNull();
    expect(viewButton('SH0006').querySelector('.fa-eye')).not.toBeNull();

    const second = Array.from(rows[1].querySelectorAll('td')).map(normalizedText);
    expect(second[1]).toBe('—');
    expect(second[3]).toBe('—');
    expect(second[4]).toBe('Successful');
    expect(second[5]).toBe('Completed');
    const secondBadge = rows[1].querySelector('td .badge');
    expect(secondBadge?.classList.contains('badge-completed')).toBe(true);
    expect(second[6]).toBe('R 1,350.00');
    expect(second[7]).toBe('17 Dec 2026 10:30 am');
  });

  it('links to the new-order page from the toolbar and renders an empty state', () => {
    const newOrderLink = root.querySelector<HTMLAnchorElement>('a.btn-navy');
    expect(newOrderLink?.getAttribute('href')).toBe('/client/orders/new');
    expect(normalizedText(newOrderLink)).toContain('New order');

    ordersRequest().flush([]);
    fixture.detectChanges();

    const empty = root.querySelector('.empty');
    expect(empty?.textContent).toContain('No orders yet.');
    const emptyLink = empty?.querySelector<HTMLAnchorElement>('a.btn-primary');
    expect(emptyLink?.getAttribute('href')).toBe('/client/orders/new');
    expect(root.querySelector('table')).toBeNull();
  });

  it('shows an inline error with toast and retries the history load', () => {
    ordersRequest().flush(
      { title: 'Internal Server Error', status: 500, detail: 'Orders service unavailable' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture.detectChanges();

    const alert = root.querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('Could not load orders.');
    expect(alert?.querySelector('button')?.textContent?.trim()).toBe('Retry');
    expect(root.querySelector('table')).toBeNull();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        position: 'top-end',
        icon: 'error',
        titleText: 'Orders service unavailable',
      }),
    );

    (alert?.querySelector('button') as HTMLButtonElement).click();
    ordersRequest().flush([clientOrder()]);
    fixture.detectChanges();

    expect(root.querySelector('[role="alert"]')).toBeNull();
    expect(root.querySelectorAll('tbody tr')).toHaveLength(1);
  });

  it('uses the fallback toast when the history error has no detail', () => {
    ordersRequest().flush(
      { title: 'Internal Server Error', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Could not load orders. Please try again.',
      }),
    );
  });

  it('leaves 401 history handling to the interceptor without a component error toast', () => {
    ordersRequest().flush(
      { title: 'Unauthorized', status: 401, detail: 'Invalid or expired token' },
      { status: 401, statusText: 'Unauthorized' },
    );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'warning',
        titleText: 'Your session has expired. Please log in again.',
      }),
    );
    expect(fire).not.toHaveBeenCalledWith(expect.objectContaining({ icon: 'error' }));
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(root.querySelector('[role="alert"]')).toBeNull();
  });

  it('opens a read-only detail dialog, loads the order, and renders details, stops and images', () => {
    ordersRequest().flush([clientOrder()]);
    fixture.detectChanges();
    const { showModal } = stubDialog();

    viewButton('SH0006').click();
    fixture.detectChanges();

    expect(showModal).toHaveBeenCalledTimes(1);
    const body = detailModal().querySelector('.modal-body');
    expect(body?.getAttribute('role')).toBe('status');
    expect(body?.getAttribute('aria-busy')).toBe('true');
    expect(normalizedText(body)).toContain('Loading order…');

    const detailRequest = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === detailUrl(6),
    );
    detailRequest.flush(clientDetail());
    fixture.detectChanges();

    expect(detailModal().querySelector('.modal-body')?.getAttribute('role')).toBeNull();
    const sliderImage = detailModal().querySelector('.slider-frame img') as HTMLImageElement;
    expect(sliderImage.getAttribute('src')).toBe('http://localhost:9000/uploads/orders/6/a.jpg');
    expect(detailModal().querySelectorAll('.slider-dot')).toHaveLength(2);

    expect(detailValue('Code')).toBe('SH0006');
    expect(detailValue('Payment status')).toBe('Pending');
    expect(detailValue('Delivery status')).toBe('Completed');
    expect(detailValue('Package type')).toBe('Standard');
    expect(detailValue('Payment method')).toBe('Cash on Delivery');
    expect(detailValue('Subtotal')).toBe('R 103.00');
    expect(detailValue('Discount')).toBe('R 0.00');
    expect(detailValue('Delivery fee')).toBe('R 10.00');
    expect(detailValue('Total')).toBe('R 113.00');
    expect(detailValue('Pickup')).toBe('20 Dec 2026 08:00 am');
    expect(detailValue('Delivery')).toBe('20 Dec 2026 02:00 pm');
    expect(detailValue('Weight')).toBe('5.5');
    expect(detailValue('Width')).toBe('30');
    expect(detailValue('Length')).toBe('40');
    expect(detailValue('Height')).toBe('20');
    expect(detailValue('Payer')).toBe('Yes');
    expect(detailValue('Note')).toBe('Call on arrival');
    expect(detailValue('Pickup contact')).toBe('Pickup Person');
    expect(detailValue('Pickup phone')).toBe('082 555 0101');
    expect(detailValue('Pickup address')).toBe('1 Main Road');
    expect(detailValue('Pickup note')).toBe('Ring bell');
    expect(detailValue('Delivery contact')).toBe('Delivery Person');
    expect(detailValue('Delivery phone')).toBe('082 555 0102');
    expect(detailValue('Delivery address')).toBe('2 Side Road');
    expect(detailValue('Delivery note')).toBe('Reception');
    expect(detailValue('Completed at')).toBe('20 Dec 2026 02:15 pm');
    expect(detailValue('Created at')).toBe('18 Dec 2026 09:00 am');
    expect(detailValue('Updated at')).toBe('20 Dec 2026 02:15 pm');

    const headerClose = detailModal().querySelector<HTMLButtonElement>(
      '.modal-header button[aria-label="Close"]',
    );
    expect(headerClose).not.toBeNull();
    expect(headerClose?.querySelector('.fa-xmark')).not.toBeNull();
    const footerButtons = Array.from(detailModal().querySelectorAll('.modal-footer button')).map(
      (button) => normalizedText(button),
    );
    expect(footerButtons).toEqual(['Close']);
    expect(detailModal().querySelector('form')).toBeNull();
    expect(detailModal().querySelector('input, select, textarea')).toBeNull();
    expect(
      Array.from(detailModal().querySelectorAll('button')).some((button) =>
        /edit|cancel order|pay/i.test(button.textContent ?? ''),
      ),
    ).toBe(false);
    httpMock.expectNone((request) => request.method !== 'GET');
  });

  it('shows a detail error with retry and toast, then renders the retried detail', () => {
    ordersRequest().flush([clientOrder()]);
    fixture.detectChanges();
    stubDialog();
    viewButton('SH0006').click();
    fixture.detectChanges();

    httpMock
      .expectOne((request) => request.method === 'GET' && request.url === detailUrl(6))
      .flush(
        { title: 'Not Found', status: 404, detail: 'Order not found: 6' },
        { status: 404, statusText: 'Not Found' },
      );
    fixture.detectChanges();

    const alert = detailModal().querySelector('[role="alert"]');
    expect(normalizedText(alert)).toContain('Could not load order.');
    expect(alert?.querySelector('button')?.textContent?.trim()).toBe('Retry');
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Order not found: 6' }),
    );

    (alert?.querySelector('button') as HTMLButtonElement).click();
    httpMock
      .expectOne((request) => request.method === 'GET' && request.url === detailUrl(6))
      .flush(clientDetail({ deliveryStatus: 'pending', completedAt: null }));
    fixture.detectChanges();

    expect(detailModal().querySelector('[role="alert"]')).toBeNull();
    expect(detailValue('Code')).toBe('SH0006');
    expect(detailValue('Completed at')).toBe('—');
  });

  it('cancels an in-flight detail request when the dialog is closed', () => {
    ordersRequest().flush([clientOrder()]);
    fixture.detectChanges();
    const { close } = stubDialog();
    viewButton('SH0006').click();
    fixture.detectChanges();

    const detailRequest = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === detailUrl(6),
    );
    const closeButton = detailModal().querySelector<HTMLButtonElement>(
      'button[aria-label="Close"]',
    ) as HTMLButtonElement;
    closeButton.click();
    fixture.detectChanges();

    expect(close).toHaveBeenCalledTimes(1);
    expect(detailRequest.cancelled).toBe(true);
  });

  it('handles the dialog cancel event by preventing default and closing', () => {
    ordersRequest().flush([clientOrder()]);
    fixture.detectChanges();
    const { close } = stubDialog();
    viewButton('SH0006').click();
    fixture.detectChanges();
    httpMock
      .expectOne((request) => request.method === 'GET' && request.url === detailUrl(6))
      .flush(clientDetail());

    const cancelEvent = new Event('cancel', { bubbles: true, cancelable: true });
    detailModal().dispatchEvent(cancelEvent);

    expect(cancelEvent.defaultPrevented).toBe(true);
    expect(close).toHaveBeenCalledTimes(1);
  });

  it('makes no presence or chat requests and opens no WebSocket', () => {
    class FakeWebSocket {
      static count = 0;
      constructor() {
        FakeWebSocket.count += 1;
      }
    }
    vi.stubGlobal('WebSocket', FakeWebSocket);

    ordersRequest().flush([clientOrder()]);
    fixture.detectChanges();

    expect(FakeWebSocket.count).toBe(0);
    httpMock.expectNone(
      (request) => request.url.includes('/api/chat') || request.url.includes('/api/presence'),
    );
  });
});
