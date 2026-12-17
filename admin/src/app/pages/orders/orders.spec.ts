import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../environments/environment';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { OrderPageResponse, OrderResponse } from '../../core/orders/orders.models';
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

function order(overrides: Partial<OrderResponse> = {}): OrderResponse {
  return {
    id: 1,
    code: 'SH0001',
    customerName: 'Naledi Khumalo',
    status: 'successful',
    total: 1350,
    paymentMethodName: 'PayFast',
    createdAt: '2026-02-01T08:00:00',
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
  let fire: typeof Swal.fire;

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
    fire = vi.mocked(Swal.fire);
    fixture = TestBed.createComponent(Orders);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    vi.useRealTimers();
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify();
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

  it('keeps New, Filters, checkboxes and row action buttons inert without HTTP requests', () => {
    ordersRequest({ page: '0', size: '10' }).flush(pageOf([order()]));
    fixture.detectChanges();

    expect(root.querySelectorAll('.row-actions button')).toHaveLength(4);

    const newLink = root.querySelector<HTMLAnchorElement>('a.btn-navy') as HTMLAnchorElement;
    newLink.addEventListener('click', (event) => event.preventDefault());
    newLink.click();

    const filters = Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find((button) =>
      button.textContent?.includes('Filters'),
    ) as HTMLButtonElement;
    filters.click();

    (root.querySelector('thead input[type="checkbox"]') as HTMLInputElement).click();
    (root.querySelector('tbody input[type="checkbox"]') as HTMLInputElement).click();
    root
      .querySelectorAll<HTMLButtonElement>('.row-actions button')
      .forEach((button) => button.click());

    httpMock.expectNone((request) => request.url === ORDERS_URL);
    expect(navigate).not.toHaveBeenCalled();
  });
});
