import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../environments/environment';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { Driver } from '../../core/fleet/fleet.models';
import { PresenceStore } from '../../core/presence/presence.store';
import {
  OrderDetailResponse,
  OrderPageResponse,
  OrderResponse,
} from '../../core/orders/orders.models';
import { Orders } from './orders';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const ORDERS_URL = `${environment.apiBaseUrl}/api/orders`;
const DRIVERS_URL = `${environment.apiBaseUrl}/api/drivers`;
const ROOMS_URL = `${environment.apiBaseUrl}/api/chat/rooms`;
const CONVERSATIONS_URL = `${environment.apiBaseUrl}/api/chat/conversations`;

const drivers: Driver[] = [
  { id: 1, name: 'Sipho Ndlovu' },
  { id: 2, name: 'Lerato Mokoena' },
];

function order(overrides: Partial<OrderResponse> = {}): OrderResponse {
  return {
    id: 1,
    code: 'SH0001',
    customerName: 'Naledi Khumalo',
    status: 'successful',
    total: 1350,
    paymentMethodName: 'PayFast',
    createdAt: '2026-02-01T08:00:00',
    driverId: 2,
    driverName: 'Lerato Mokoena',
    ...overrides,
  };
}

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
    deliveryDate: '2026-02-02',
    deliveryTime: '14:30:00',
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

function pageOf(
  content: OrderResponse[],
  overrides: Partial<OrderPageResponse> = {},
): OrderPageResponse {
  return {
    content,
    page: 0,
    size: 10,
    totalElements: content.length,
    totalPages: content.length === 0 ? 0 : 1,
    ...overrides,
  };
}

describe('Orders', () => {
  let fixture: ComponentFixture<Orders>;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [Orders],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fire = vi.mocked(Swal.fire) as unknown as ReturnType<typeof vi.fn>;
    fixture = TestBed.createComponent(Orders);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    vi.useRealTimers();
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  const ordersRequest = (params: Record<string, string>) =>
    httpMock.expectOne((request) => {
      if (request.url !== ORDERS_URL || request.method !== 'GET') return false;
      const keys = request.params.keys();
      return (
        keys.length === Object.keys(params).length &&
        Object.entries(params).every(([key, value]) => request.params.get(key) === value)
      );
    });

  const pagerButton = (label: string): HTMLButtonElement =>
    Array.from(root.querySelectorAll<HTMLButtonElement>('.pager button')).find(
      (button) => button.textContent?.trim() === label,
    ) as HTMLButtonElement;

  const normalizedText = (element: Element | null | undefined): string =>
    (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

  const orderModal = (): HTMLDialogElement =>
    root.querySelector('#order-modal') as HTMLDialogElement;

  const modalField = (name: string): HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement =>
    orderModal().querySelector(`[name="${name}"]`) as
      HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement;

  const modalButtonWithText = (label: string): HTMLButtonElement | undefined =>
    Array.from(orderModal().querySelectorAll<HTMLButtonElement>('button')).find(
      (button) => (button.textContent ?? '').trim() === label,
    );

  const modalSubmitButton = (): HTMLButtonElement =>
    orderModal().querySelector<HTMLButtonElement>('button[type="submit"]') as HTMLButtonElement;

  const modalCloseIcon = (): HTMLButtonElement =>
    orderModal().querySelector<HTMLButtonElement>(
      'button[aria-label="Close"]',
    ) as HTMLButtonElement;

  const modalImage = (): HTMLImageElement =>
    orderModal().querySelector('.slider-frame img') as HTMLImageElement;

  const detailValue = (label: string): string => {
    const item = Array.from(orderModal().querySelectorAll('.detail-item')).find(
      (element) => (element.querySelector('dt')?.textContent ?? '').trim() === label,
    );
    return (item?.querySelector('dd')?.textContent ?? '').trim();
  };

  const optionTexts = (name: string): string[] =>
    Array.from((modalField(name) as HTMLSelectElement).querySelectorAll('option')).map((option) =>
      (option.textContent ?? '').trim(),
    );

  const stubOrderModal = () => {
    const showModal = vi.fn();
    const close = vi.fn();
    orderModal().showModal = showModal;
    orderModal().close = close;
    return { showModal, close };
  };

  const rowFor = (id: number): HTMLTableRowElement =>
    Array.from(root.querySelectorAll<HTMLTableRowElement>('tbody tr')).find(
      (row) => normalizedText(row.querySelector('td:nth-child(2)')) === String(id),
    ) as HTMLTableRowElement;

  const rowButton = (id: number, label: string): HTMLButtonElement =>
    rowFor(id).querySelector<HTMLButtonElement>(
      `button[aria-label="${label}"]`,
    ) as HTMLButtonElement;

  const detailUrl = (id: number): string => `${ORDERS_URL}/${id}`;

  const expectModalRequests = (id: number) => ({
    detail: httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === detailUrl(id),
    ),
    drivers: httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === DRIVERS_URL,
    ),
  });

  const openOrderModal = (id: number, action: 'View' | 'Edit'): void => {
    rowButton(id, action).click();
    fixture.detectChanges();
  };

  const setModalSelect = (name: string, value: string): void => {
    const select = modalField(name) as HTMLSelectElement;
    select.value = value;
    select.dispatchEvent(new Event('change', { bubbles: true }));
    fixture.detectChanges();
  };

  const setModalInput = (name: string, value: string): void => {
    const input = modalField(name) as HTMLInputElement | HTMLTextAreaElement;
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  };

  const submitOrderForm = (): Event => {
    const form = orderModal().querySelector('form') as HTMLFormElement;
    const event = new Event('submit', { bubbles: true, cancelable: true });
    form.dispatchEvent(event);
    return event;
  };

  const settle = async (): Promise<void> => {
    await Promise.resolve();
    await Promise.resolve();
    await fixture.whenStable();
    fixture.detectChanges();
  };

  it('loads page 0 size 10 on init, shows loading, then renders the table', () => {
    expect(root.querySelector('[role="status"]')?.textContent).toContain('Loading orders…');

    const request = ordersRequest({ page: '0', size: '10' });
    expect(request.request.headers.has('Authorization')).toBe(false);
    request.flush(pageOf([order()]));
    fixture.detectChanges();

    expect(root.querySelector('[role="status"]')).toBeNull();
    const headers = Array.from(root.querySelectorAll('thead th')).map((th) =>
      (th.textContent ?? '').trim(),
    );
    expect(headers).toEqual([
      '',
      'ID',
      'Code',
      'User',
      'Status',
      'Total',
      'Method',
      'Created at',
      'Actions',
    ]);
    expect(root.querySelectorAll('tbody tr')).toHaveLength(1);
  });

  it('renders API rows with formatted status, ZAR total, method fallback and date', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([
        order({
          id: 5,
          code: 'SH0005',
          customerName: 'Naledi Khumalo',
          status: 'successful',
          total: 1350,
          paymentMethodName: 'EFT',
          createdAt: '2026-02-01T08:00:00',
        }),
        order({
          id: 4,
          code: 'SH0004',
          customerName: 'James Naidoo',
          status: 'mystery',
          total: 277,
          paymentMethodName: null,
          createdAt: null,
        }),
      ]),
    );
    fixture.detectChanges();

    const rows = Array.from(root.querySelectorAll<HTMLTableRowElement>('tbody tr'));
    expect(rows).toHaveLength(2);

    const firstCells = Array.from(rows[0].querySelectorAll('td')).map(normalizedText);
    expect(firstCells[1]).toBe('5');
    expect(firstCells[2]).toBe('SH0005');
    expect(firstCells[3]).toBe('Naledi Khumalo');
    expect(firstCells[4]).toBe('Successful');
    expect(firstCells[5]).toContain('R 1,350.00');
    expect(rows[0].querySelector('td small')?.textContent?.trim()).toBe('Successful');
    expect(firstCells[6]).toBe('EFT');
    expect(firstCells[7]).toBe('01 Feb 2026 08:00 am');

    const secondCells = Array.from(rows[1].querySelectorAll('td')).map(normalizedText);
    expect(secondCells[4]).toBe('mystery');
    expect(secondCells[5]).toContain('R 277.00');
    expect(rows[1].querySelector('td small')?.textContent?.trim()).toBe('mystery');
    expect(secondCells[6]).toBe('—');
    expect(secondCells[7]).toBe('—');
    expect(normalizedText(root.querySelector('.count'))).toBe('Showing 2 results');
  });

  it('renders the empty state with zero count and no pager', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([], { totalElements: 0, totalPages: 0 }));
    fixture.detectChanges();

    expect(root.querySelector('.empty')?.textContent).toContain('No orders found.');
    expect(root.querySelector('table')).toBeNull();
    expect(normalizedText(root.querySelector('.count'))).toBe('Showing 0 results');
    expect(root.querySelector('.pager')).toBeNull();
  });

  it('shows inline error with ProblemDetail detail and retries the current query', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([order()], { totalElements: 25, totalPages: 3 }),
    );
    fixture.detectChanges();
    pagerButton('Next').click();
    ordersRequest({ page: '1', size: '10' }).flush(
      { title: 'Internal Server Error', status: 500, detail: 'Orders service unavailable' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture.detectChanges();

    const alert = root.querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('Could not load orders.');
    expect(alert?.querySelector('button')?.textContent?.trim()).toBe('Retry');
    expect(root.querySelector('table')).toBeNull();
    expect(normalizedText(root.querySelector('.count'))).toBe('Showing 0 results');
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
    ordersRequest({ page: '1', size: '10' }).flush(
      pageOf([order({ id: 6 })], { page: 1, totalElements: 25, totalPages: 3 }),
    );
    fixture.detectChanges();

    expect(root.querySelector('[role="alert"]')).toBeNull();
    expect(root.querySelectorAll('tbody tr')).toHaveLength(1);
    expect(normalizedText(root.querySelector('.count'))).toBe('Showing 25 results');
    expect(normalizedText(root.querySelector('.pager'))).toContain('Page 2 of 3');
  });

  it('uses the fallback error toast when the ProblemDetail detail is missing', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      { title: 'Internal Server Error', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture.detectChanges();

    expect(root.querySelector('[role="alert"]')?.textContent).toContain('Could not load orders.');
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Could not load orders. Please try again.',
      }),
    );
  });

  it('leaves 401 handling to the interceptor without a component error toast', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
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
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(root.querySelector('[role="alert"]')).toBeNull();
  });

  it('debounces trimmed search input, resets page to 0, and reloads unfiltered when cleared', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([order()], { totalElements: 25, totalPages: 3 }),
    );
    fixture.detectChanges();
    pagerButton('Next').click();
    ordersRequest({ page: '1', size: '10' }).flush(
      pageOf([order({ id: 2 })], { page: 1, totalElements: 25, totalPages: 3 }),
    );
    fixture.detectChanges();

    vi.useFakeTimers();
    const search = root.querySelector<HTMLInputElement>('input[type="search"]') as HTMLInputElement;
    search.value = '  SH0001  ';
    search.dispatchEvent(new Event('input', { bubbles: true }));

    vi.advanceTimersByTime(299);
    httpMock.expectNone((request) => request.url === ORDERS_URL);
    vi.advanceTimersByTime(1);
    ordersRequest({ page: '0', size: '10', search: 'SH0001' }).flush(
      pageOf([order({ code: 'SH0001' })]),
    );
    fixture.detectChanges();
    expect(normalizedText(root.querySelector('tbody tr'))).toContain('SH0001');

    search.value = '';
    search.dispatchEvent(new Event('input', { bubbles: true }));
    vi.advanceTimersByTime(300);
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order()]));
    fixture.detectChanges();
    expect(root.querySelector('.pager')).toBeNull();
  });

  it('cancels a pending debounced search when the component is destroyed', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order()]));
    fixture.detectChanges();

    vi.useFakeTimers();
    const search = root.querySelector<HTMLInputElement>('input[type="search"]') as HTMLInputElement;
    search.value = 'SH0001';
    search.dispatchEvent(new Event('input', { bubbles: true }));

    fixture.destroy();
    vi.advanceTimersByTime(300);
    httpMock.expectNone((request) => request.url === ORDERS_URL);
  });

  it('offers 10/25/50 rows per page and resets to page 0 on change', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([order()], { totalElements: 30, totalPages: 3 }),
    );
    fixture.detectChanges();
    const select = root.querySelector<HTMLSelectElement>(
      'select[aria-label="Rows per page"]',
    ) as HTMLSelectElement;
    expect(Array.from(select.options).map((option) => option.textContent?.trim())).toEqual([
      '10',
      '25',
      '50',
    ]);
    expect(select.value).toBe('10');

    pagerButton('Next').click();
    ordersRequest({ page: '1', size: '10' }).flush(
      pageOf([order({ id: 2 })], { page: 1, totalElements: 30, totalPages: 3 }),
    );
    fixture.detectChanges();

    select.value = '25';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    ordersRequest({ page: '0', size: '25' }).flush(
      pageOf([order()], { size: 25, totalElements: 30, totalPages: 2 }),
    );
    fixture.detectChanges();

    expect(select.value).toBe('25');
    expect(normalizedText(root.querySelector('.pager'))).toContain('Page 1 of 2');
  });

  it('hides the pager when there is only one page', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([order()], { totalElements: 1, totalPages: 1 }),
    );
    fixture.detectChanges();

    expect(root.querySelector('.pager')).toBeNull();
    expect(normalizedText(root.querySelector('.count'))).toBe('Showing 1 results');
  });

  it('navigates pager pages with Prev/Next bounds and disables out-of-range buttons', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([order()], { totalElements: 25, totalPages: 3 }),
    );
    fixture.detectChanges();

    expect(normalizedText(root.querySelector('.pager'))).toContain('Page 1 of 3');
    expect(pagerButton('Prev').disabled).toBe(true);
    expect(pagerButton('Next').disabled).toBe(false);

    pagerButton('Prev').click();
    httpMock.expectNone((request) => request.url === ORDERS_URL);

    pagerButton('Next').click();
    ordersRequest({ page: '1', size: '10' }).flush(
      pageOf([order({ id: 2 })], { page: 1, totalElements: 25, totalPages: 3 }),
    );
    fixture.detectChanges();
    expect(normalizedText(root.querySelector('.pager'))).toContain('Page 2 of 3');
    expect(pagerButton('Prev').disabled).toBe(false);
    expect(pagerButton('Next').disabled).toBe(false);

    pagerButton('Next').click();
    ordersRequest({ page: '2', size: '10' }).flush(
      pageOf([order({ id: 3 })], { page: 2, totalElements: 25, totalPages: 3 }),
    );
    fixture.detectChanges();
    expect(normalizedText(root.querySelector('.pager'))).toContain('Page 3 of 3');
    expect(pagerButton('Prev').disabled).toBe(false);
    expect(pagerButton('Next').disabled).toBe(true);

    pagerButton('Next').click();
    httpMock.expectNone((request) => request.url === ORDERS_URL);

    pagerButton('Prev').click();
    ordersRequest({ page: '1', size: '10' }).flush(
      pageOf([order({ id: 2 })], { page: 1, totalElements: 25, totalPages: 3 }),
    );
    fixture.detectChanges();
    expect(normalizedText(root.querySelector('.pager'))).toContain('Page 2 of 3');
  });

  it('renders eye View and pen Edit icons and keeps New, Filters, checkboxes and Print inert', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    const { showModal } = stubOrderModal();

    const actionButtons = Array.from(
      root.querySelectorAll<HTMLButtonElement>('.row-actions button'),
    );
    expect(actionButtons.map((button) => button.getAttribute('aria-label'))).toEqual([
      'Chat',
      'Print',
      'View',
      'Edit',
    ]);
    expect(rowButton(5, 'Chat').querySelector('.fa-comments')).not.toBeNull();
    expect(rowButton(5, 'Print').querySelector('.fa-print')).not.toBeNull();
    expect(rowButton(5, 'View').querySelector('.fa-eye')).not.toBeNull();
    expect(rowButton(5, 'Edit').querySelector('.fa-pen')).not.toBeNull();

    const newLink = root.querySelector<HTMLAnchorElement>('a.btn-navy') as HTMLAnchorElement;
    newLink.addEventListener('click', (event) => event.preventDefault());
    newLink.click();

    const filters = Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find((button) =>
      button.textContent?.includes('Filters'),
    ) as HTMLButtonElement;
    filters.click();

    (root.querySelector('thead input[type="checkbox"]') as HTMLInputElement).click();
    (root.querySelector('tbody input[type="checkbox"]') as HTMLInputElement).click();
    rowButton(5, 'Print').click();
    fixture.detectChanges();

    expect(showModal).not.toHaveBeenCalled();
    httpMock.expectNone((request) => request.url === ORDERS_URL || request.url === DRIVERS_URL);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('disables the chat icon for unassigned and cancelled orders with explanatory titles', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([
        order({ id: 5, driverId: null, driverName: null }),
        order({ id: 6, code: 'SH0006', status: 'cancelled', driverId: 2 }),
      ]),
    );
    fixture.detectChanges();

    const unassigned = rowButton(5, 'Chat');
    expect(unassigned.disabled).toBe(true);
    expect(unassigned.getAttribute('title')).toBe('Assign a driver to start a chat');
    const cancelled = rowButton(6, 'Chat');
    expect(cancelled.disabled).toBe(true);
    expect(cancelled.getAttribute('title')).toBe('Chat unavailable for cancelled orders');

    unassigned.click();
    cancelled.click();
    fixture.detectChanges();

    httpMock.expectNone(ROOMS_URL);
    httpMock.expectNone(CONVERSATIONS_URL);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('creates a room, refreshes conversations and navigates to the room query on chat click', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();

    const button = rowButton(5, 'Chat');
    expect(button.disabled).toBe(false);
    expect(button.getAttribute('title')).toBe('Message driver');
    button.click();
    fixture.detectChanges();

    const post = httpMock.expectOne(
      (request) => request.method === 'POST' && request.url === ROOMS_URL,
    );
    expect(post.request.body).toEqual({ orderId: 5 });
    expect(rowButton(5, 'Chat').disabled).toBe(true);
    expect(navigate).not.toHaveBeenCalled();

    post.flush({
      roomId: 'o5a1d2',
      orderId: 5,
      orderCode: 'SH0005',
      counterpart: { userId: 2, name: 'Lerato Mokoena', role: 'driver' },
      counterpartOnline: false,
      createdAt: '2026-12-18T13:00:00Z',
    });
    fixture.detectChanges();

    expect(rowButton(5, 'Chat').disabled).toBe(false);
    const conversations = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === CONVERSATIONS_URL,
    );
    expect(navigate).toHaveBeenCalledWith(['/chat'], { queryParams: { room: 'o5a1d2' } });
    conversations.flush([]);
  });

  it('shows the ProblemDetail toast and stays on the page when opening chat fails', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();

    rowButton(5, 'Chat').click();
    fixture.detectChanges();
    httpMock
      .expectOne((request) => request.method === 'POST' && request.url === ROOMS_URL)
      .flush(
        { title: 'Conflict', status: 409, detail: 'Driver is no longer assigned' },
        { status: 409, statusText: 'Conflict' },
      );
    fixture.detectChanges();

    expect(navigate).not.toHaveBeenCalled();
    expect(rowButton(5, 'Chat').disabled).toBe(false);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'error',
        titleText: 'Driver is no longer assigned',
      }),
    );
    httpMock.expectNone(CONVERSATIONS_URL);
  });

  it('uses the fallback chat error toast and leaves 401 handling to the interceptor', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([order({ id: 5 }), order({ id: 6, code: 'SH0006' })]),
    );
    fixture.detectChanges();

    rowButton(5, 'Chat').click();
    fixture.detectChanges();
    httpMock
      .expectOne((request) => request.method === 'POST' && request.url === ROOMS_URL)
      .flush(
        { title: 'Internal Server Error', status: 500 },
        { status: 500, statusText: 'Internal Server Error' },
      );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Could not open chat. Please try again.',
      }),
    );
    expect(navigate).not.toHaveBeenCalled();

    rowButton(6, 'Chat').click();
    fixture.detectChanges();
    httpMock
      .expectOne((request) => request.method === 'POST' && request.url === ROOMS_URL)
      .flush(
        { title: 'Unauthorized', status: 401, detail: 'Invalid or expired token' },
        { status: 401, statusText: 'Unauthorized' },
      );
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'warning',
        titleText: 'Your session has expired. Please log in again.',
      }),
    );
    expect(fire).not.toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Invalid or expired token' }),
    );
    httpMock.expectNone(CONVERSATIONS_URL);
  });

  it('shows the driver online dot only while the assigned driver is online', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5, driverId: 2 })]));
    fixture.detectChanges();

    expect(rowButton(5, 'Chat').querySelector('.online-dot')).toBeNull();

    const store = TestBed.inject(PresenceStore);
    store.applyPresence('ONLINE', '2');
    fixture.detectChanges();
    expect(rowButton(5, 'Chat').querySelector('.online-dot')).not.toBeNull();

    store.applyPresence('OFFLINE', '2');
    fixture.detectChanges();
    expect(rowButton(5, 'Chat').querySelector('.online-dot')).toBeNull();
  });

  it('opens the view modal with parallel detail and driver loading, placeholder slider and all fields', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    const { showModal } = stubOrderModal();
    openOrderModal(5, 'View');

    expect(showModal).toHaveBeenCalledTimes(1);
    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Order details',
    );
    const loading = orderModal().querySelector('[role="status"]');
    expect(loading?.textContent).toContain('Loading order…');
    expect(loading?.getAttribute('aria-busy')).toBe('true');
    expect(modalButtonWithText('Cancel order')).toBeUndefined();
    expect(modalButtonWithText('Edit')).toBeUndefined();

    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    expect(orderModal().querySelector('[role="status"]')).toBeNull();
    expect(modalImage().getAttribute('src')).toBe('assets/placeholder-1.svg');
    expect(modalImage().alt).toBe('No image available');
    expect(orderModal().querySelectorAll('.slider-dot')).toHaveLength(3);
    expect(detailValue('Code')).toBe('SH0005');
    expect(detailValue('Status')).toBe('Successful');
    expect(detailValue('Delivery status')).toBe('Pending');
    expect(detailValue('Customer name')).toBe('Naledi Khumalo');
    expect(detailValue('Email')).toBe('naledi@example.co.za');
    expect(detailValue('Phone')).toBe('082 555 0101');
    expect(detailValue('Driver')).toBe('Lerato Mokoena');
    expect(detailValue('Package type')).toBe('Standard');
    expect(detailValue('Payment method')).toBe('PayFast');
    expect(detailValue('Subtotal')).toBe('R 1,200.00');
    expect(detailValue('Discount')).toBe('R 50.00');
    expect(detailValue('Delivery fee')).toBe('R 150.00');
    expect(detailValue('Commission')).toBe('R 50.00');
    expect(detailValue('Total')).toBe('R 1,350.00');
    expect(detailValue('Pickup')).toBe('01 Feb 2026 08:00 am');
    expect(detailValue('Delivery')).toBe('02 Feb 2026 02:30 pm');
    expect(detailValue('Weight')).toBe('12.5');
    expect(detailValue('Width')).toBe('30');
    expect(detailValue('Length')).toBe('40');
    expect(detailValue('Height')).toBe('20');
    expect(detailValue('Payer')).toBe('Yes');
    expect(detailValue('Note')).toBe('Call on arrival');
    expect(detailValue('Reason')).toBe('—');
    expect(detailValue('Pickup stop contact')).toBe('—');
    expect(detailValue('Pickup stop phone')).toBe('—');
    expect(detailValue('Pickup stop address')).toBe('—');
    expect(detailValue('Pickup stop note')).toBe('—');
    expect(detailValue('Delivery stop contact')).toBe('—');
    expect(detailValue('Delivery stop phone')).toBe('—');
    expect(detailValue('Delivery stop address')).toBe('—');
    expect(detailValue('Delivery stop note')).toBe('—');
    expect(detailValue('Created at')).toBe('01 Feb 2026 08:00 am');
    expect(detailValue('Updated at')).toBe('01 Feb 2026 09:00 am');
    expect(detailValue('Completed at')).toBe('—');
    expect(modalButtonWithText('Close')).toBeDefined();
    expect(modalButtonWithText('Cancel order')).toBeDefined();
    expect(modalButtonWithText('Edit')).toBeDefined();
    httpMock.expectNone(() => true);
  });

  it('renders nullable detail fields with fallbacks and real order images', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([order({ id: 6, code: 'SH0006', status: 'failed' })]),
    );
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(6, 'View');
    const requests = expectModalRequests(6);
    requests.detail.flush(
      orderDetail({
        id: 6,
        code: 'SH0006',
        status: 'failed',
        driverId: null,
        driverName: null,
        packageTypeId: null,
        packageTypeName: null,
        paymentMethodName: null,
        subTotal: null,
        discount: null,
        deliveryFee: null,
        commission: null,
        total: 277,
        pickupDate: null,
        pickupTime: null,
        deliveryDate: '2026-02-02',
        deliveryTime: null,
        weight: null,
        width: null,
        length: null,
        height: null,
        payer: false,
        note: null,
        reason: 'Customer requested',
        images: ['assets/order.jpg'],
      }),
    );
    requests.drivers.flush(drivers);
    fixture.detectChanges();

    expect(modalImage().getAttribute('src')).toBe('assets/order.jpg');
    expect(modalImage().alt).toBe('Order images image 1 of 1');
    expect(detailValue('Status')).toBe('Failed');
    expect(detailValue('Driver')).toBe('Unassigned');
    expect(detailValue('Package type')).toBe('—');
    expect(detailValue('Payment method')).toBe('—');
    expect(detailValue('Subtotal')).toBe('—');
    expect(detailValue('Discount')).toBe('—');
    expect(detailValue('Delivery fee')).toBe('—');
    expect(detailValue('Commission')).toBe('—');
    expect(detailValue('Total')).toBe('R 277.00');
    expect(detailValue('Pickup')).toBe('—');
    expect(detailValue('Delivery')).toBe('—');
    expect(detailValue('Weight')).toBe('—');
    expect(detailValue('Width')).toBe('—');
    expect(detailValue('Length')).toBe('—');
    expect(detailValue('Height')).toBe('—');
    expect(detailValue('Payer')).toBe('No');
    expect(detailValue('Note')).toBe('—');
    expect(detailValue('Reason')).toBe('Customer requested');
    expect(detailValue('Delivery status')).toBe('Pending');
    expect(detailValue('Completed at')).toBe('—');
    expect(detailValue('Pickup stop contact')).toBe('—');
    expect(detailValue('Pickup stop phone')).toBe('—');
    expect(detailValue('Pickup stop address')).toBe('—');
    expect(detailValue('Pickup stop note')).toBe('—');
    expect(detailValue('Delivery stop contact')).toBe('—');
    expect(detailValue('Delivery stop phone')).toBe('—');
    expect(detailValue('Delivery stop address')).toBe('—');
    expect(detailValue('Delivery stop note')).toBe('—');
  });

  it('renders completed delivery details, stop fields and uploaded images in the slider', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.detail.flush(
      orderDetail({
        deliveryStatus: 'completed',
        completedAt: '2026-02-02T15:45:00',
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
          note: 'Leave at reception',
        },
        images: [
          'http://localhost:9000/uploads/orders/5/first.jpg',
          'http://localhost:9000/uploads/orders/5/second.png',
        ],
      }),
    );
    requests.drivers.flush(drivers);
    fixture.detectChanges();

    expect(detailValue('Delivery status')).toBe('Completed');
    expect(detailValue('Completed at')).toBe('02 Feb 2026 03:45 pm');
    expect(detailValue('Pickup stop contact')).toBe('Naledi Khumalo');
    expect(detailValue('Pickup stop phone')).toBe('082 555 0101');
    expect(detailValue('Pickup stop address')).toBe('12 Long Street, Cape Town');
    expect(detailValue('Pickup stop note')).toBe('Ring the bell');
    expect(detailValue('Delivery stop contact')).toBe('James Naidoo');
    expect(detailValue('Delivery stop phone')).toBe('083 555 0102');
    expect(detailValue('Delivery stop address')).toBe('45 Main Road, Durban');
    expect(detailValue('Delivery stop note')).toBe('Leave at reception');

    expect(modalImage().getAttribute('src')).toBe(
      'http://localhost:9000/uploads/orders/5/first.jpg',
    );
    expect(modalImage().alt).toBe('Order images image 1 of 2');
    expect(orderModal().querySelectorAll('.slider-dot')).toHaveLength(2);

    (orderModal().querySelector('.slider-nav.next') as HTMLButtonElement).click();
    fixture.detectChanges();

    expect(modalImage().getAttribute('src')).toBe(
      'http://localhost:9000/uploads/orders/5/second.png',
    );
    expect(modalImage().alt).toBe('Order images image 2 of 2');
  });

  it('switches from view to edit mode without refetching, with driver, status and note editable', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    (modalButtonWithText('Edit') as HTMLButtonElement).click();
    fixture.detectChanges();

    httpMock.expectNone(() => true);
    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Edit order',
    );
    expect(modalImage().getAttribute('src')).toBe('assets/placeholder-1.svg');
    expect(optionTexts('driverId')).toEqual(['Unassigned', 'Sipho Ndlovu', 'Lerato Mokoena']);
    expect((modalField('driverId') as HTMLSelectElement).value).toBe('2');
    expect(optionTexts('status')).toEqual(['Pending', 'Request', 'Review', 'Failed', 'Successful']);
    expect((modalField('status') as HTMLSelectElement).value).toBe('successful');
    const note = modalField('note') as HTMLTextAreaElement;
    expect(note.tagName).toBe('TEXTAREA');
    expect(note.value).toBe('Call on arrival');
    expect(note.getAttribute('maxlength')).toBe('191');
    expect(modalField('driverId').disabled).toBe(false);
    expect(modalField('status').disabled).toBe(false);
    expect(note.disabled).toBe(false);
    expect(detailValue('Code')).toBe('SH0005');
    expect(detailValue('Customer name')).toBe('Naledi Khumalo');
    expect(detailValue('Total')).toBe('R 1,350.00');
    expect(detailValue('Payer')).toBe('Yes');
    expect(modalButtonWithText('Cancel')).toBeDefined();
    expect(modalSubmitButton().textContent?.trim()).toBe('Save changes');
    expect(modalButtonWithText('Edit')).toBeUndefined();
  });

  it('opens edit mode directly from the pen and opens cancelled rows read-only', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([order({ id: 5 }), order({ id: 6, code: 'SH0006', status: 'cancelled' })]),
    );
    fixture.detectChanges();
    const { close } = stubOrderModal();

    openOrderModal(5, 'Edit');
    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Edit order',
    );
    expect(orderModal().querySelector('[role="status"]')?.textContent).toContain('Loading order…');
    const first = expectModalRequests(5);
    first.drivers.flush(drivers);
    first.detail.flush(orderDetail());
    fixture.detectChanges();
    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Edit order',
    );
    expect((modalField('driverId') as HTMLSelectElement).value).toBe('2');
    expect((modalField('status') as HTMLSelectElement).value).toBe('successful');

    modalCloseIcon().click();
    fixture.detectChanges();
    expect(close).toHaveBeenCalledTimes(1);

    openOrderModal(6, 'Edit');
    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Order details',
    );
    const second = expectModalRequests(6);
    second.drivers.flush(drivers);
    second.detail.flush(
      orderDetail({
        id: 6,
        code: 'SH0006',
        status: 'cancelled',
        reason: 'Customer requested',
      }),
    );
    fixture.detectChanges();

    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Order details',
    );
    expect(detailValue('Status')).toBe('Cancelled');
    expect(detailValue('Reason')).toBe('Customer requested');
    expect(modalButtonWithText('Close')).toBeDefined();
    expect(modalButtonWithText('Cancel order')).toBeUndefined();
    expect(modalButtonWithText('Edit')).toBeUndefined();
    expect(modalField('driverId')).toBeNull();
  });

  it('forces view mode when detail returns a cancelled order even from the edit pen', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'Edit');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail({ status: 'cancelled', reason: 'Duplicate' }));
    fixture.detectChanges();

    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Order details',
    );
    expect(modalField('driverId')).toBeNull();
    expect(modalButtonWithText('Edit')).toBeUndefined();
    expect(modalButtonWithText('Cancel order')).toBeUndefined();
    expect(modalButtonWithText('Close')).toBeDefined();
    expect(detailValue('Status')).toBe('Cancelled');
  });

  it('isolates driver load failure, shows details and disables the driver select in edit mode', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.drivers.flush(
      { detail: 'Drivers unavailable' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    expect(orderModal().querySelector('.error-state')).toBeNull();
    expect(detailValue('Code')).toBe('SH0005');
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'error',
        titleText: 'Could not load drivers.',
      }),
    );
    expect(modalButtonWithText('Edit')).toBeDefined();

    (modalButtonWithText('Edit') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(modalField('driverId').disabled).toBe(true);
    expect(optionTexts('driverId')).toEqual(['Unassigned']);
    expect(modalField('status').disabled).toBe(false);
    expect(modalField('note').disabled).toBe(false);
  });

  it('shows an inline detail error and Retry that refetches only the detail when drivers loaded', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(
      { title: 'Not Found', status: 404, detail: 'Order not available' },
      { status: 404, statusText: 'Not Found' },
    );
    fixture.detectChanges();

    const alert = orderModal().querySelector('.error-state[role="alert"]');
    expect(alert?.textContent).toContain('Could not load order.');
    expect(alert?.querySelector('button')?.textContent?.trim()).toBe('Retry');
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Order not available' }),
    );

    (alert?.querySelector('button') as HTMLButtonElement).click();
    fixture.detectChanges();
    const retry = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === detailUrl(5),
    );
    httpMock.expectNone((request) => request.method === 'GET' && request.url === DRIVERS_URL);
    expect(orderModal().querySelector('[role="status"]')?.textContent).toContain('Loading order…');
    retry.flush(orderDetail());
    fixture.detectChanges();

    expect(orderModal().querySelector('.error-state')).toBeNull();
    expect(detailValue('Code')).toBe('SH0005');
    expect(fire).toHaveBeenCalledTimes(1);
  });

  it('Retry refetches the detail and failed drivers together', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.drivers.flush(
      { detail: 'Drivers down' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    requests.detail.flush(
      { title: 'Internal Server Error', status: 500, detail: 'Order service unavailable' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture.detectChanges();

    expect(orderModal().querySelector('.error-state')?.textContent).toContain(
      'Could not load order.',
    );
    expect(fire).toHaveBeenCalledTimes(2);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Could not load drivers.' }),
    );
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Order service unavailable' }),
    );

    (orderModal().querySelector('.error-state button') as HTMLButtonElement).click();
    fixture.detectChanges();
    const retryDetail = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === detailUrl(5),
    );
    const retryDrivers = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === DRIVERS_URL,
    );
    expect(orderModal().querySelector('[role="status"]')?.textContent).toContain('Loading order…');
    retryDrivers.flush(drivers);
    retryDetail.flush(orderDetail());
    fixture.detectChanges();

    expect(orderModal().querySelector('.error-state')).toBeNull();
    expect(detailValue('Code')).toBe('SH0005');
    (modalButtonWithText('Edit') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(modalField('driverId').disabled).toBe(false);
    expect(optionTexts('driverId')).toEqual(['Unassigned', 'Sipho Ndlovu', 'Lerato Mokoena']);
  });

  it('uses the fallback detail error toast when the ProblemDetail detail is missing', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(
      { title: 'Internal Server Error', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Could not load order. Please try again.',
      }),
    );
    expect(orderModal().querySelector('.error-state')?.textContent).toContain(
      'Could not load order.',
    );
  });

  it('leaves 401 detail and driver failures to the interceptor without component toasts or error state', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.detail.flush(
      { detail: 'Invalid or expired token' },
      { status: 401, statusText: 'Unauthorized' },
    );
    requests.drivers.flush(
      { detail: 'Invalid or expired token' },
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
    expect(orderModal().querySelector('[role="alert"]')).toBeNull();
    expect(orderModal().querySelector('.error-state')).toBeNull();
    expect(orderModal().querySelector('[role="status"]')).toBeNull();
  });

  it('updates an order with PUT, blocks closing while pending, returns to view and reloads', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    const { close } = stubOrderModal();
    openOrderModal(5, 'Edit');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    setModalSelect('driverId', '');
    setModalSelect('status', 'pending');
    setModalInput('note', '  Delivered to reception  ');
    const event = submitOrderForm();
    fixture.detectChanges();

    expect(event.defaultPrevented).toBe(true);
    const put = httpMock.expectOne(
      (request) => request.method === 'PUT' && request.url === detailUrl(5),
    );
    expect(put.request.body).toEqual({
      driverId: null,
      status: 'pending',
      note: 'Delivered to reception',
    });
    const status = orderModal().querySelector('[role="status"]');
    expect(status?.textContent).toContain('Updating order…');
    expect(status?.getAttribute('aria-busy')).toBe('true');
    expect(modalSubmitButton().disabled).toBe(true);
    expect(modalSubmitButton().textContent?.trim()).toBe('Saving…');
    expect(modalButtonWithText('Cancel')?.disabled).toBe(true);
    expect(modalCloseIcon().disabled).toBe(true);
    const cancelEvent = new Event('cancel', { cancelable: true });
    orderModal().dispatchEvent(cancelEvent);
    expect(cancelEvent.defaultPrevented).toBe(true);
    modalCloseIcon().click();
    expect(close).not.toHaveBeenCalled();

    put.flush(
      orderDetail({
        status: 'pending',
        driverId: null,
        driverName: null,
        note: 'Delivered to reception',
      }),
    );
    fixture.detectChanges();

    expect(close).not.toHaveBeenCalled();
    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Order details',
    );
    expect(detailValue('Status')).toBe('Pending');
    expect(detailValue('Driver')).toBe('Unassigned');
    expect(detailValue('Note')).toBe('Delivered to reception');
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'success',
        titleText: 'Order updated.',
      }),
    );

    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5, status: 'pending' })]));
    fixture.detectChanges();
    expect(normalizedText(rowFor(5).querySelector('td:nth-child(5)'))).toBe('Pending');
    expect(modalButtonWithText('Edit')).toBeDefined();
  });

  it('sends a null note when blank and the selected numeric driver id', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'Edit');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    setModalSelect('driverId', '1');
    setModalSelect('status', 'review');
    setModalInput('note', '   ');
    submitOrderForm();
    fixture.detectChanges();

    const put = httpMock.expectOne(
      (request) => request.method === 'PUT' && request.url === detailUrl(5),
    );
    expect(put.request.body).toEqual({ driverId: 1, status: 'review', note: null });
    put.flush(
      orderDetail({
        status: 'review',
        driverId: 1,
        driverName: 'Sipho Ndlovu',
        note: null,
      }),
    );
    fixture.detectChanges();
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5, status: 'review' })]));
    fixture.detectChanges();

    expect(detailValue('Driver')).toBe('Sipho Ndlovu');
    expect(detailValue('Note')).toBe('—');
  });

  it('keeps edit mode with values and toasts ProblemDetail on update failure', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    const { close } = stubOrderModal();
    openOrderModal(5, 'Edit');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    setModalSelect('driverId', '1');
    setModalSelect('status', 'failed');
    setModalInput('note', 'Will fail');
    submitOrderForm();
    fixture.detectChanges();
    httpMock
      .expectOne((request) => request.method === 'PUT' && request.url === detailUrl(5))
      .flush(
        { title: 'Conflict', status: 409, detail: 'Cancelled orders cannot be modified' },
        { status: 409, statusText: 'Conflict' },
      );
    fixture.detectChanges();

    expect(close).not.toHaveBeenCalled();
    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Edit order',
    );
    expect((modalField('driverId') as HTMLSelectElement).value).toBe('1');
    expect((modalField('status') as HTMLSelectElement).value).toBe('failed');
    expect((modalField('note') as HTMLTextAreaElement).value).toBe('Will fail');
    expect(orderModal().querySelector('[role="status"]')).toBeNull();
    expect(modalSubmitButton().disabled).toBe(false);
    expect(modalSubmitButton().textContent?.trim()).toBe('Save changes');
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'error',
        titleText: 'Cancelled orders cannot be modified',
      }),
    );
    httpMock.expectNone((request) => request.method === 'GET' && request.url === ORDERS_URL);
  });

  it('uses the fallback update error toast when the ProblemDetail detail is missing', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'Edit');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    submitOrderForm();
    fixture.detectChanges();
    httpMock
      .expectOne((request) => request.method === 'PUT' && request.url === detailUrl(5))
      .flush(
        { title: 'Internal Server Error', status: 500 },
        { status: 500, statusText: 'Internal Server Error' },
      );
    fixture.detectChanges();

    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Edit order',
    );
    expect(modalSubmitButton().disabled).toBe(false);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Could not update order. Please try again.',
      }),
    );
  });

  it('relies on the interceptor for 401 update responses without a component error toast', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    const { close } = stubOrderModal();
    openOrderModal(5, 'Edit');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    setModalInput('note', 'Keep me');
    submitOrderForm();
    fixture.detectChanges();
    httpMock
      .expectOne((request) => request.method === 'PUT' && request.url === detailUrl(5))
      .flush({ detail: 'Invalid or expired token' }, { status: 401, statusText: 'Unauthorized' });
    fixture.detectChanges();

    expect(close).not.toHaveBeenCalled();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'warning',
        titleText: 'Your session has expired. Please log in again.',
      }),
    );
    expect(fire).not.toHaveBeenCalledWith(expect.objectContaining({ icon: 'error' }));
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Edit order',
    );
    expect((modalField('note') as HTMLTextAreaElement).value).toBe('Keep me');
    expect(modalSubmitButton().disabled).toBe(false);
  });

  it('confirms cancellation with a SweetAlert2 dialog and makes no request when dismissed', async () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    fire.mockResolvedValueOnce({ isConfirmed: false });
    (modalButtonWithText('Cancel order') as HTMLButtonElement).click();
    await settle();

    expect(fire).toHaveBeenCalledTimes(1);
    const config = fire.mock.calls[0][0] as {
      inputValidator: (value: string) => string | undefined;
    };
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        title: 'Cancel order?',
        text: 'This will mark the order as cancelled. It will remain in the list.',
        input: 'textarea',
        inputPlaceholder: 'Reason (optional)',
        inputAttributes: { maxlength: '191', 'aria-label': 'Cancellation reason' },
        showCancelButton: true,
        confirmButtonText: 'Cancel order',
        cancelButtonText: 'Keep order',
      }),
    );
    expect(config.inputValidator('short')).toBeUndefined();
    expect(config.inputValidator('x'.repeat(192))).toBe('Reason must be 191 characters or fewer.');
    httpMock.expectNone((request) => request.method === 'POST');
    expect(orderModal().querySelector('[role="status"]')).toBeNull();
    expect(modalButtonWithText('Edit')).toBeDefined();
    expect(modalButtonWithText('Cancel order')).toBeDefined();
  });

  it('cancels an order after confirmation, blocks closing while pending, shows cancelled view and reloads', async () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    const { close } = stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    fire.mockResolvedValueOnce({ isConfirmed: true, value: '  Customer requested  ' });
    (modalButtonWithText('Cancel order') as HTMLButtonElement).click();
    await settle();

    const post = httpMock.expectOne(
      (request) => request.method === 'POST' && request.url === `${detailUrl(5)}/cancel`,
    );
    expect(post.request.body).toEqual({ reason: 'Customer requested' });
    const status = orderModal().querySelector('[role="status"]');
    expect(status?.textContent).toContain('Cancelling order…');
    expect(status?.getAttribute('aria-busy')).toBe('true');
    expect(modalButtonWithText('Close')?.disabled).toBe(true);
    expect(modalButtonWithText('Cancel order')?.disabled).toBe(true);
    expect(modalButtonWithText('Edit')?.disabled).toBe(true);
    expect(modalCloseIcon().disabled).toBe(true);
    const cancelEvent = new Event('cancel', { cancelable: true });
    orderModal().dispatchEvent(cancelEvent);
    expect(cancelEvent.defaultPrevented).toBe(true);
    modalCloseIcon().click();
    expect(close).not.toHaveBeenCalled();

    post.flush(orderDetail({ status: 'cancelled', reason: 'Customer requested' }));
    fixture.detectChanges();

    expect(close).not.toHaveBeenCalled();
    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Order details',
    );
    expect(detailValue('Status')).toBe('Cancelled');
    expect(detailValue('Reason')).toBe('Customer requested');
    expect(modalButtonWithText('Close')).toBeDefined();
    expect(modalButtonWithText('Cancel order')).toBeUndefined();
    expect(modalButtonWithText('Edit')).toBeUndefined();
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'success',
        titleText: 'Order cancelled.',
      }),
    );

    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5, status: 'cancelled' })]));
    fixture.detectChanges();
    expect(normalizedText(rowFor(5).querySelector('td:nth-child(5)'))).toBe('Cancelled');
  });

  it('sends a null cancel reason when the confirmation reason is blank', async () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    fire.mockResolvedValueOnce({ isConfirmed: true, value: '   ' });
    (modalButtonWithText('Cancel order') as HTMLButtonElement).click();
    await settle();

    const post = httpMock.expectOne(
      (request) => request.method === 'POST' && request.url === `${detailUrl(5)}/cancel`,
    );
    expect(post.request.body).toEqual({ reason: null });
    post.flush(orderDetail({ status: 'cancelled', reason: null }));
    fixture.detectChanges();
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5, status: 'cancelled' })]));
    fixture.detectChanges();
    expect(detailValue('Reason')).toBe('—');
  });

  it('restores the prior modal state and toasts ProblemDetail when cancellation fails', async () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order({ id: 5 })]));
    fixture.detectChanges();
    stubOrderModal();
    openOrderModal(5, 'View');
    const requests = expectModalRequests(5);
    requests.drivers.flush(drivers);
    requests.detail.flush(orderDetail());
    fixture.detectChanges();

    fire.mockResolvedValueOnce({ isConfirmed: true, value: 'Customer requested' });
    (modalButtonWithText('Cancel order') as HTMLButtonElement).click();
    await settle();
    httpMock
      .expectOne((request) => request.method === 'POST' && request.url === `${detailUrl(5)}/cancel`)
      .flush(
        { title: 'Conflict', status: 409, detail: 'Order is already cancelled' },
        { status: 409, statusText: 'Conflict' },
      );
    fixture.detectChanges();

    expect(orderModal().querySelector('[role="status"]')).toBeNull();
    expect(detailValue('Status')).toBe('Successful');
    expect(modalButtonWithText('Edit')?.disabled).toBe(false);
    expect(modalButtonWithText('Cancel order')?.disabled).toBe(false);
    expect(modalButtonWithText('Edit')).toBeDefined();
    expect(modalCloseIcon().disabled).toBe(false);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'error',
        titleText: 'Order is already cancelled',
      }),
    );
    httpMock.expectNone((request) => request.method === 'GET' && request.url === ORDERS_URL);
  });

  it('closes and resets the modal, cancels in-flight loads and preserves list state', () => {
    ordersRequest({ page: '0', size: '10' }).flush(
      pageOf([order({ id: 5 })], { totalElements: 25, totalPages: 3 }),
    );
    fixture.detectChanges();
    pagerButton('Next').click();
    ordersRequest({ page: '1', size: '10' }).flush(
      pageOf([order({ id: 6 })], { page: 1, totalElements: 25, totalPages: 3 }),
    );
    fixture.detectChanges();
    expect(normalizedText(root.querySelector('.pager'))).toContain('Page 2 of 3');

    const { close } = stubOrderModal();
    openOrderModal(6, 'View');
    const requests = expectModalRequests(6);
    expect(orderModal().querySelector('[role="status"]')?.textContent).toContain('Loading order…');
    const idleCancel = new Event('cancel', { cancelable: true });
    orderModal().dispatchEvent(idleCancel);
    expect(idleCancel.defaultPrevented).toBe(false);

    (modalButtonWithText('Close') as HTMLButtonElement).click();
    fixture.detectChanges();

    expect(close).toHaveBeenCalledTimes(1);
    expect(requests.detail.cancelled).toBe(true);
    expect(requests.drivers.cancelled).toBe(true);
    expect(orderModal().querySelector('[role="status"]')).toBeNull();
    expect(orderModal().querySelector('#order-modal-title')?.textContent?.trim()).toBe(
      'Order details',
    );
    expect(modalButtonWithText('Cancel order')).toBeUndefined();
    expect(normalizedText(root.querySelector('.pager'))).toContain('Page 2 of 3');
    expect(normalizedText(rowFor(6))).toContain('SH0001');
    httpMock.expectNone((request) => request.method === 'GET' && request.url === ORDERS_URL);
  });
});
