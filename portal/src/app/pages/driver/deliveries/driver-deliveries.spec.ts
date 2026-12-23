import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import { DriverOrderResponse } from '../../../core/driver/driver.models';
import { DriverDeliveries } from './driver-deliveries';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const ORDERS_URL = `${environment.apiBaseUrl}/api/driver/orders`;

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
    note: 'Call on arrival',
    pickupStop: {
      name: 'Pickup Person',
      phone: '082 555 0111',
      address: '1 Main Road',
      note: 'Ring bell',
    },
    deliveryStop: {
      name: 'Delivery Person',
      phone: '082 555 0122',
      address: '2 Side Road',
      note: 'Reception',
    },
    images: ['http://localhost:9000/uploads/orders/1/a.jpg'],
    completedAt: null,
    createdAt: '2026-12-18T10:00:00',
    ...overrides,
  };
}

describe('DriverDeliveries', () => {
  let fixture: ComponentFixture<DriverDeliveries>;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [DriverDeliveries],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fire = vi.mocked(Swal.fire) as unknown as ReturnType<typeof vi.fn>;
    fixture = TestBed.createComponent(DriverDeliveries);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  const ordersRequest = () =>
    httpMock.expectOne((request) => request.method === 'GET' && request.url === ORDERS_URL);

  const cards = (): HTMLElement[] =>
    Array.from(root.querySelectorAll<HTMLElement>('.delivery-card'));

  const cardFor = (code: string): HTMLElement =>
    cards().find((card) => card.querySelector('h3')?.textContent?.trim() === code) as HTMLElement;

  const completeButton = (code: string): HTMLButtonElement | null =>
    cardFor(code).querySelector<HTMLButtonElement>('.delivery-footer button');

  const chatButton = (code: string): HTMLButtonElement | null =>
    cardFor(code).querySelector<HTMLButtonElement>('.delivery-actions .chat-btn');

  const normalizedText = (element: Element | null | undefined): string =>
    (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

  const settle = async (): Promise<void> => {
    await Promise.resolve();
    await Promise.resolve();
    await Promise.resolve();
    fixture.detectChanges();
  };

  it('shows a screen-reader-visible skeleton while loading and an empty state when there are no deliveries', () => {
    const status = root.querySelector('[role="status"]');
    expect(status?.getAttribute('aria-live')).toBe('polite');
    expect(status?.getAttribute('aria-busy')).toBe('true');
    expect(status?.textContent).toContain('Loading deliveries…');
    expect(root.querySelectorAll('.delivery-card')).toHaveLength(2);

    ordersRequest().flush([]);
    fixture.detectChanges();

    expect(root.querySelector('[role="status"]')).toBeNull();
    expect(root.querySelector('.empty')?.textContent).toContain('No assigned deliveries.');
    expect(root.querySelectorAll('.delivery-card')).toHaveLength(0);
  });

  it('renders delivery cards with fields, stops, badges and images sorted pending-first', () => {
    ordersRequest().flush([
      driverOrder({
        id: 3,
        code: 'SH0003',
        deliveryStatus: 'completed',
        completedAt: '2026-12-18T12:00:00',
        createdAt: '2026-12-18T12:00:00',
      }),
      driverOrder({
        id: 1,
        code: 'SH0001',
        createdAt: '2026-12-18T09:00:00',
      }),
      driverOrder({
        id: 2,
        code: 'SH0002',
        createdAt: '2026-12-18T10:00:00',
      }),
      driverOrder({
        id: 4,
        code: 'SH0004',
        createdAt: '2026-12-18T10:00:00',
      }),
      driverOrder({
        id: 5,
        code: 'SH0005',
        deliveryStatus: 'completed',
        completedAt: '2026-12-17T12:00:00',
        createdAt: '2026-12-17T10:00:00',
      }),
    ]);
    fixture.detectChanges();

    expect(cards().map((card) => card.querySelector('h3')?.textContent?.trim())).toEqual([
      'SH0004',
      'SH0002',
      'SH0001',
      'SH0003',
      'SH0005',
    ]);

    const pending = cardFor('SH0001');
    expect(normalizedText(pending.querySelector('.customer'))).toBe(
      'Naledi Khumalo · 082 555 0101',
    );
    const badges = Array.from(pending.querySelectorAll('.badges .badge')).map(normalizedText);
    expect(badges).toEqual(['Pending', 'Pending']);
    expect(pending.querySelectorAll('.badges .badge')[0].classList.contains('badge-pending')).toBe(
      true,
    );
    const summary = normalizedText(pending.querySelector('.summary-grid'));
    expect(summary).toContain('Standard');
    expect(summary).toContain('5.5 kg');
    expect(summary).toContain('R 113.00');
    expect(summary).toContain('20 Dec 2026 08:00 am');
    expect(summary).toContain('20 Dec 2026 02:00 pm');
    expect(summary).toContain('Call on arrival');
    expect(summary).not.toContain('Completed at');

    const pickupStop = normalizedText(
      pending.querySelector('.stop-card[aria-label="Pickup stop"]'),
    );
    expect(pickupStop).toContain('Pickup Person');
    expect(pickupStop).toContain('082 555 0111');
    expect(pickupStop).toContain('1 Main Road');
    expect(pickupStop).toContain('Ring bell');
    const deliveryStop = normalizedText(
      pending.querySelector('.stop-card[aria-label="Delivery stop"]'),
    );
    expect(deliveryStop).toContain('Delivery Person');
    expect(deliveryStop).toContain('082 555 0122');
    expect(deliveryStop).toContain('2 Side Road');
    expect(deliveryStop).toContain('Reception');

    expect(pending.querySelector('.slider-frame img')?.getAttribute('src')).toBe(
      'http://localhost:9000/uploads/orders/1/a.jpg',
    );
    expect(completeButton('SH0001')?.textContent?.trim()).toBe('Mark complete');
    expect(completeButton('SH0001')?.disabled).toBe(false);
    expect(chatButton('SH0001')).not.toBeNull();
    expect(chatButton('SH0001')?.disabled).toBe(false);
    expect(chatButton('SH0001')?.querySelector('.fa-comments')).not.toBeNull();

    const completed = cardFor('SH0003');
    const completedBadges = Array.from(completed.querySelectorAll('.badges .badge'));
    expect(normalizedText(completedBadges[0])).toBe('Completed');
    expect(completedBadges[0].classList.contains('badge-completed')).toBe(true);
    expect(normalizedText(completed.querySelector('.summary-grid'))).toContain(
      '18 Dec 2026 12:00 pm',
    );
    expect(completeButton('SH0003')).toBeNull();
    expect(chatButton('SH0003')).not.toBeNull();
    expect(chatButton('SH0003')?.disabled).toBe(false);
  });

  it('shows an inline error with toast and retries loading deliveries', () => {
    ordersRequest().flush(
      { title: 'Internal Server Error', status: 500, detail: 'Deliveries unavailable' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture.detectChanges();

    const alert = root.querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('Could not load deliveries.');
    expect(alert?.querySelector('button')?.textContent?.trim()).toBe('Retry');
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Deliveries unavailable' }),
    );
    expect(root.querySelectorAll('.delivery-card')).toHaveLength(0);

    (alert?.querySelector('button') as HTMLButtonElement).click();
    ordersRequest().flush([driverOrder()]);
    fixture.detectChanges();

    expect(root.querySelector('[role="alert"]')).toBeNull();
    expect(cards()).toHaveLength(1);
  });

  it('leaves 401 loading errors to the interceptor', () => {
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
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(root.querySelector('[role="alert"]')).toBeNull();
  });

  it('asks for confirmation and does nothing when the confirmation is cancelled', async () => {
    ordersRequest().flush([driverOrder()]);
    fixture.detectChanges();
    fire.mockResolvedValueOnce({ isConfirmed: false });

    completeButton('SH0001')?.click();
    await settle();

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        title: 'Mark delivery complete?',
        text: expect.stringContaining('SH0001'),
        showCancelButton: true,
        confirmButtonText: 'Mark complete',
        cancelButtonText: 'Cancel',
      }),
    );
    httpMock.expectNone((request) => request.method === 'POST');
    expect(completeButton('SH0001')?.textContent?.trim()).toBe('Mark complete');
    expect(fire).toHaveBeenCalledTimes(1);
  });

  it('confirms completion, updates and re-sorts the list, and shows a success toast', async () => {
    ordersRequest().flush([
      driverOrder({ id: 1, code: 'SH0001', createdAt: '2026-12-18T10:00:00' }),
      driverOrder({ id: 2, code: 'SH0002', createdAt: '2026-12-18T09:00:00' }),
      driverOrder({
        id: 3,
        code: 'SH0003',
        deliveryStatus: 'completed',
        completedAt: '2026-12-18T11:00:00',
        createdAt: '2026-12-18T08:00:00',
      }),
    ]);
    fixture.detectChanges();

    completeButton('SH0001')?.click();
    await settle();

    const request = httpMock.expectOne(
      (req) => req.method === 'POST' && req.url === `${ORDERS_URL}/1/complete`,
    );
    fixture.detectChanges();
    expect(completeButton('SH0001')?.disabled).toBe(true);
    expect(completeButton('SH0001')?.textContent?.trim()).toBe('Completing…');
    expect(completeButton('SH0002')?.disabled).toBe(true);

    request.flush(
      driverOrder({
        id: 1,
        code: 'SH0001',
        deliveryStatus: 'completed',
        completedAt: '2026-12-18T12:30:00',
        createdAt: '2026-12-18T10:00:00',
      }),
    );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'success', titleText: 'Delivery marked complete.' }),
    );
    expect(fire).toHaveBeenCalledTimes(2);
    expect(cards().map((card) => card.querySelector('h3')?.textContent?.trim())).toEqual([
      'SH0002',
      'SH0001',
      'SH0003',
    ]);
    expect(completeButton('SH0001')).toBeNull();
    const completedCard = cardFor('SH0001');
    expect(normalizedText(completedCard.querySelector('.summary-grid'))).toContain(
      '18 Dec 2026 12:30 pm',
    );
    expect(completedCard.querySelector('.badges .badge')?.textContent?.trim()).toBe('Completed');
  });

  it('shows a ProblemDetail error toast when completion fails and restores the button', async () => {
    ordersRequest().flush([driverOrder()]);
    fixture.detectChanges();

    completeButton('SH0001')?.click();
    await settle();

    httpMock
      .expectOne((req) => req.method === 'POST' && req.url === `${ORDERS_URL}/1/complete`)
      .flush(
        { title: 'Conflict', status: 409, detail: 'Order is already completed' },
        { status: 409, statusText: 'Conflict' },
      );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Order is already completed' }),
    );
    expect(completeButton('SH0001')?.disabled).toBe(false);
    expect(completeButton('SH0001')?.textContent?.trim()).toBe('Mark complete');
    expect(cards()).toHaveLength(1);
  });

  it('skips a component error toast on 401 completion and lets the interceptor redirect', async () => {
    ordersRequest().flush([driverOrder()]);
    fixture.detectChanges();

    completeButton('SH0001')?.click();
    await settle();

    httpMock
      .expectOne((req) => req.method === 'POST' && req.url === `${ORDERS_URL}/1/complete`)
      .flush(
        { title: 'Unauthorized', status: 401, detail: 'Invalid or expired token' },
        { status: 401, statusText: 'Unauthorized' },
      );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'warning',
        titleText: 'Your session has expired. Please log in again.',
      }),
    );
    expect(fire).not.toHaveBeenCalledWith(expect.objectContaining({ icon: 'error' }));
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(completeButton('SH0001')?.disabled).toBe(false);
  });

  it('guards against double confirmation and double completion requests', async () => {
    ordersRequest().flush([driverOrder()]);
    fixture.detectChanges();

    const button = completeButton('SH0001') as HTMLButtonElement;
    button.click();
    button.click();
    await settle();

    expect(fire).toHaveBeenCalledTimes(1);
    const requests = httpMock.match(
      (req) => req.method === 'POST' && req.url === `${ORDERS_URL}/1/complete`,
    );
    expect(requests).toHaveLength(1);

    requests[0].flush(
      driverOrder({
        deliveryStatus: 'completed',
        completedAt: '2026-12-18T12:30:00',
      }),
    );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledTimes(2);
    expect(fire).toHaveBeenLastCalledWith(
      expect.objectContaining({ icon: 'success', titleText: 'Delivery marked complete.' }),
    );
  });
});
