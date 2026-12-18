import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../../environments/environment';
import { authInterceptor } from '../../../core/auth/auth.interceptor';
import {
  CreateClientOrderRequest,
  DeliveryZoneResponse,
  PackageTypeResponse,
} from '../../../core/client/client-orders.models';
import { ClientNewOrder } from './client-new-order';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const BASE_URL = `${environment.apiBaseUrl}/api/client`;
const PACKAGE_TYPES_URL = `${BASE_URL}/package-types`;
const ZONES_URL = `${BASE_URL}/delivery-zones`;
const ORDERS_URL = `${BASE_URL}/orders`;

const DEFAULT_TYPES: PackageTypeResponse[] = [
  { id: 1, name: 'Document' },
  { id: 2, name: 'Standard' },
];
const DEFAULT_ZONES: DeliveryZoneResponse[] = [
  { id: 1, name: 'Central' },
  { id: 2, name: 'North' },
];

function todayIso(): string {
  const now = new Date();
  const year = now.getFullYear();
  const month = String(now.getMonth() + 1).padStart(2, '0');
  const day = String(now.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

function makeFile(name: string, type: string, size = 1024): File {
  const file = new File(['content'], name, { type });
  Object.defineProperty(file, 'size', { value: size, configurable: true });
  return file;
}

describe('ClientNewOrder', () => {
  let fixture: ComponentFixture<ClientNewOrder>;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: typeof Swal.fire;

  let originalCreateUrl: PropertyDescriptor | undefined;
  let originalRevokeUrl: PropertyDescriptor | undefined;
  let createObjectURL: ReturnType<typeof vi.fn>;
  let revokeObjectURL: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    originalCreateUrl = Object.getOwnPropertyDescriptor(URL, 'createObjectURL');
    originalRevokeUrl = Object.getOwnPropertyDescriptor(URL, 'revokeObjectURL');
    let counter = 0;
    createObjectURL = vi.fn(() => `blob:preview-${++counter}`);
    revokeObjectURL = vi.fn();
    Object.defineProperty(URL, 'createObjectURL', {
      value: createObjectURL,
      configurable: true,
      writable: true,
    });
    Object.defineProperty(URL, 'revokeObjectURL', {
      value: revokeObjectURL,
      configurable: true,
      writable: true,
    });
    await TestBed.configureTestingModule({
      imports: [ClientNewOrder],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fire = vi.mocked(Swal.fire);
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    if (originalCreateUrl) {
      Object.defineProperty(URL, 'createObjectURL', originalCreateUrl);
    } else {
      delete (URL as unknown as { createObjectURL?: unknown }).createObjectURL;
    }
    if (originalRevokeUrl) {
      Object.defineProperty(URL, 'revokeObjectURL', originalRevokeUrl);
    } else {
      delete (URL as unknown as { revokeObjectURL?: unknown }).revokeObjectURL;
    }
    httpMock.verify({ ignoreCancelled: true });
  });

  const create = (): void => {
    fixture = TestBed.createComponent(ClientNewOrder);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  };

  const expectOptionRequests = () => {
    const types = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === PACKAGE_TYPES_URL,
    );
    const zones = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === ZONES_URL,
    );
    return { types, zones };
  };

  const createWithOptions = (
    types: PackageTypeResponse[] = DEFAULT_TYPES,
    zones: DeliveryZoneResponse[] = DEFAULT_ZONES,
  ): void => {
    create();
    const { types: typesRequest, zones: zonesRequest } = expectOptionRequests();
    typesRequest.flush(types);
    zonesRequest.flush(zones);
    fixture.detectChanges();
  };

  const control = (name: string): HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement =>
    root.querySelector(`[formControlName="${name}"]`) as
      | HTMLInputElement
      | HTMLSelectElement
      | HTMLTextAreaElement;

  const setInput = (name: string, value: string): void => {
    const element = control(name);
    element.value = value;
    element.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  };

  const setSelect = (name: string, value: string): void => {
    const element = control(name) as HTMLSelectElement;
    element.value = value;
    element.dispatchEvent(new Event('change', { bubbles: true }));
    fixture.detectChanges();
  };

  const fillValid = (): void => {
    setSelect('packageTypeId', '2');
    setSelect('deliveryZoneId', '1');
    setInput('weight', '5.5');
    setInput('pickupDate', '2026-12-20');
    setInput('pickupTime', '08:30');
    setInput('pickupContactName', 'Pickup Person');
    setInput('pickupPhone', '082 555 0101');
    setInput('pickupAddress', '1 Main Road');
    setInput('deliveryContactName', 'Delivery Person');
    setInput('deliveryPhone', '082 555 0102');
    setInput('deliveryAddress', '2 Side Road');
  };

  const submit = (): Event => {
    const event = new Event('submit', { bubbles: true, cancelable: true });
    root.querySelector('form')?.dispatchEvent(event);
    fixture.detectChanges();
    return event;
  };

  const errorTexts = (): string[] =>
    Array.from(root.querySelectorAll('.field-error')).map((element) =>
      (element.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );

  const imageInput = (): HTMLInputElement =>
    root.querySelector('#order-images') as HTMLInputElement;

  const selectFiles = (files: File[]): void => {
    const input = imageInput();
    Object.defineProperty(input, 'files', { value: files, configurable: true });
    input.dispatchEvent(new Event('change', { bubbles: true }));
    fixture.detectChanges();
  };

  const previewItems = (): HTMLLIElement[] =>
    Array.from(root.querySelectorAll<HTMLLIElement>('.image-preview'));

  const ordersPost = () =>
    httpMock.expectOne((request) => request.method === 'POST' && request.url === ORDERS_URL);

  const createdOrderResponse = () => ({
    id: 9,
    code: 'SH0009',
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
    pickupTime: '08:30',
    deliveryDate: '2026-12-20',
    deliveryTime: '09:15',
    weight: 5.5,
    width: null,
    length: null,
    height: 20.5,
    payer: true,
    note: 'Fragile',
    pickupStop: null,
    deliveryStop: null,
    images: [],
    completedAt: null,
    createdAt: '2026-12-18T09:00:00',
    updatedAt: '2026-12-18T09:00:00',
  });

  it('loads package types and delivery zones independently and renders their options', () => {
    create();

    const { types, zones } = expectOptionRequests();
    const packageSelect = control('packageTypeId') as HTMLSelectElement;
    const zoneSelect = control('deliveryZoneId') as HTMLSelectElement;
    expect(packageSelect.options[0].textContent?.trim()).toBe('Loading package types…');
    expect(zoneSelect.options[0].textContent?.trim()).toBe('Loading delivery zones…');
    expect(packageSelect.getAttribute('aria-busy')).toBe('true');
    expect(zoneSelect.getAttribute('aria-busy')).toBe('true');

    types.flush(DEFAULT_TYPES);
    fixture.detectChanges();

    expect(Array.from(packageSelect.options).map((option) => option.textContent?.trim())).toEqual([
      'Select package type',
      'Document',
      'Standard',
    ]);
    expect(packageSelect.getAttribute('aria-busy')).toBeNull();
    expect(zoneSelect.getAttribute('aria-busy')).toBe('true');
    expect(zoneSelect.options[0].textContent?.trim()).toBe('Loading delivery zones…');

    zones.flush(DEFAULT_ZONES);
    fixture.detectChanges();

    expect(Array.from(zoneSelect.options).map((option) => option.textContent?.trim())).toEqual([
      'Select delivery zone',
      'Central',
      'North',
    ]);
    expect(zoneSelect.getAttribute('aria-busy')).toBeNull();
  });

  it('handles a package-types load error with an independent retry', () => {
    create();
    const { types, zones } = expectOptionRequests();
    types.flush(
      { title: 'Internal Server Error', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );
    zones.flush(DEFAULT_ZONES);
    fixture.detectChanges();

    const packageField = control('packageTypeId').closest('.field') as HTMLElement;
    const zoneField = control('deliveryZoneId').closest('.field') as HTMLElement;
    expect(packageField.querySelector('[role="alert"]')?.textContent).toContain(
      'Could not load package types.',
    );
    expect(zoneField.querySelector('[role="alert"]')).toBeNull();
    expect((control('packageTypeId') as HTMLSelectElement).options[0].textContent?.trim()).toBe(
      'Could not load package types',
    );

    packageField.querySelector<HTMLButtonElement>('.option-retry')?.click();
    fixture.detectChanges();
    const retry = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === PACKAGE_TYPES_URL,
    );
    retry.flush(DEFAULT_TYPES);
    fixture.detectChanges();

    expect(packageField.querySelector('[role="alert"]')).toBeNull();
    expect(
      Array.from((control('packageTypeId') as HTMLSelectElement).options).map((option) =>
        (option.textContent ?? '').trim(),
      ),
    ).toEqual(['Select package type', 'Document', 'Standard']);
  });

  it('handles a delivery-zones load error with an independent retry', () => {
    create();
    const { types, zones } = expectOptionRequests();
    types.flush(DEFAULT_TYPES);
    zones.flush(
      { title: 'Internal Server Error', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture.detectChanges();

    const packageField = control('packageTypeId').closest('.field') as HTMLElement;
    const zoneField = control('deliveryZoneId').closest('.field') as HTMLElement;
    expect(packageField.querySelector('[role="alert"]')).toBeNull();
    expect(zoneField.querySelector('[role="alert"]')?.textContent).toContain(
      'Could not load delivery zones.',
    );

    zoneField.querySelector<HTMLButtonElement>('.option-retry')?.click();
    fixture.detectChanges();
    const retry = httpMock.expectOne(
      (request) => request.method === 'GET' && request.url === ZONES_URL,
    );
    retry.flush(DEFAULT_ZONES);
    fixture.detectChanges();

    expect(zoneField.querySelector('[role="alert"]')).toBeNull();
    expect(
      Array.from((control('deliveryZoneId') as HTMLSelectElement).options).map((option) =>
        (option.textContent ?? '').trim(),
      ),
    ).toEqual(['Select delivery zone', 'Central', 'North']);
  });

  it('renders the pickup date minimum as today and the camera-capture image input attributes', () => {
    createWithOptions();

    const pickupDate = control('pickupDate') as HTMLInputElement;
    expect(pickupDate.type).toBe('date');
    expect(pickupDate.getAttribute('min')).toBe(todayIso());
    expect(pickupDate.required).toBe(true);

    const input = imageInput();
    expect(input.type).toBe('file');
    expect(input.getAttribute('accept')).toBe('image/jpeg,image/png,image/webp');
    expect(input.getAttribute('capture')).toBe('environment');
    expect(input.multiple).toBe(true);
  });

  it('marks required fields, renders inline errors and sends no order HTTP on invalid submit', () => {
    createWithOptions();

    const event = submit();

    expect(event.defaultPrevented).toBe(true);
    const errors = errorTexts();
    expect(errors).toContain('Package type is required.');
    expect(errors).toContain('Delivery zone is required.');
    expect(errors).toContain('Weight is required.');
    expect(errors).toContain('Pickup date is required.');
    expect(errors).toContain('Pickup time is required.');
    expect(errors).toContain('Pickup contact name is required.');
    expect(errors).toContain('Pickup phone is required.');
    expect(errors).toContain('Pickup address is required.');
    expect(errors).toContain('Delivery contact name is required.');
    expect(errors).toContain('Delivery phone is required.');
    expect(errors).toContain('Delivery address is required.');
    httpMock.expectNone((request) => request.method === 'POST' && request.url === ORDERS_URL);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('rejects whitespace-only required text', () => {
    createWithOptions();
    fillValid();
    setInput('pickupContactName', '   ');
    submit();

    expect(errorTexts()).toContain('Pickup contact name is required.');
    httpMock.expectNone((request) => request.method === 'POST' && request.url === ORDERS_URL);
  });

  it('validates positive decimal weights and optional dimensions', () => {
    createWithOptions();
    fillValid();

    setInput('weight', '0');
    submit();
    expect(errorTexts()).toContain('Weight must be greater than 0.');

    setInput('weight', '123456789.12');
    submit();
    expect(errorTexts()).toContain('Weight can have up to 8 digits and 2 decimal places.');

    setInput('weight', '5.5');
    setInput('width', '0');
    submit();
    expect(errorTexts()).toContain('Width must be greater than 0.');

    setInput('width', '');
    setInput('length', '1.234');
    submit();
    expect(errorTexts()).toContain('Length can have up to 8 digits and 2 decimal places.');

    setInput('length', '');
    setInput('height', '123456789');
    submit();
    expect(errorTexts()).toContain('Height can have up to 8 digits and 2 decimal places.');
    httpMock.expectNone((request) => request.method === 'POST' && request.url === ORDERS_URL);
  });

  it('enforces the 191 character maximum on notes', () => {
    createWithOptions();
    fillValid();
    setInput('note', 'x'.repeat(192));
    submit();

    expect(errorTexts()).toContain('Order note must be 191 characters or fewer.');
    httpMock.expectNone((request) => request.method === 'POST' && request.url === ORDERS_URL);
  });

  it('validates delivery schedule consistency', () => {
    createWithOptions();
    fillValid();

    setInput('deliveryDate', '2026-12-19');
    submit();
    expect(errorTexts()).toContain('Delivery date cannot be before the pickup date.');
    httpMock.expectNone((request) => request.method === 'POST' && request.url === ORDERS_URL);

    setInput('deliveryDate', '');
    setInput('deliveryTime', '09:00');
    submit();
    expect(errorTexts()).toContain('Delivery time requires a delivery date.');
    httpMock.expectNone((request) => request.method === 'POST' && request.url === ORDERS_URL);

    setInput('pickupTime', '12:00');
    setInput('deliveryDate', '2026-12-20');
    setInput('deliveryTime', '11:00');
    submit();
    expect(errorTexts()).toContain('Delivery time cannot be before the pickup time.');
    httpMock.expectNone((request) => request.method === 'POST' && request.url === ORDERS_URL);
  });

  it('shows previews for valid images with object URLs and revokes on remove', () => {
    createWithOptions();
    const first = makeFile('box.jpg', 'image/jpeg');
    const second = makeFile('label.webp', 'image/webp');

    selectFiles([first, second]);

    expect(createObjectURL).toHaveBeenCalledTimes(2);
    expect(createObjectURL).toHaveBeenCalledWith(first);
    expect(createObjectURL).toHaveBeenCalledWith(second);
    const previews = previewItems();
    expect(previews).toHaveLength(2);
    expect(previews[0].querySelector('img')?.getAttribute('src')).toBe('blob:preview-1');
    expect(previews[0].querySelector('img')?.getAttribute('alt')).toBe('box.jpg');
    expect(previews[0].textContent).toContain('box.jpg');
    expect(previews[1].querySelector('img')?.getAttribute('src')).toBe('blob:preview-2');

    previews[0].querySelector<HTMLButtonElement>('button')?.click();
    fixture.detectChanges();

    expect(revokeObjectURL).toHaveBeenCalledWith('blob:preview-1');
    expect(previewItems()).toHaveLength(1);
    expect(previewItems()[0].textContent).toContain('label.webp');
    expect(fire).not.toHaveBeenCalled();
  });

  it('rejects unsupported image types', () => {
    createWithOptions();
    selectFiles([makeFile('animation.gif', 'image/gif')]);

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Only JPEG, PNG or WebP images are allowed.',
      }),
    );
    expect(createObjectURL).not.toHaveBeenCalled();
    expect(previewItems()).toHaveLength(0);
  });

  it('rejects empty image files', () => {
    createWithOptions();
    selectFiles([makeFile('empty.jpg', 'image/jpeg', 0)]);

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Image files cannot be empty.' }),
    );
    expect(previewItems()).toHaveLength(0);
  });

  it('rejects images larger than 5 MB and accepts exactly 5 MB', () => {
    createWithOptions();
    const limit = 5 * 1024 * 1024;

    selectFiles([makeFile('huge.jpg', 'image/jpeg', limit + 1)]);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'Each image must be 5 MB or smaller.' }),
    );
    expect(previewItems()).toHaveLength(0);

    selectFiles([makeFile('exact.png', 'image/png', limit)]);
    expect(previewItems()).toHaveLength(1);
    expect(previewItems()[0].textContent).toContain('exact.png');
  });

  it('rejects more than five images in total', () => {
    createWithOptions();
    const six = Array.from({ length: 6 }, (_, index) =>
      makeFile(`image-${index}.jpg`, 'image/jpeg'),
    );

    selectFiles(six);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'You can attach at most 5 images.' }),
    );
    expect(previewItems()).toHaveLength(0);

    selectFiles(six.slice(0, 5));
    expect(previewItems()).toHaveLength(5);

    selectFiles([makeFile('sixth.jpg', 'image/jpeg')]);
    expect(fire).toHaveBeenCalledTimes(2);
    expect(fire).toHaveBeenLastCalledWith(
      expect.objectContaining({ titleText: 'You can attach at most 5 images.' }),
    );
    expect(previewItems()).toHaveLength(5);
  });

  it('submits a trimmed payload and image files as FormData, disables while saving, then navigates', async () => {
    createWithOptions();
    setSelect('packageTypeId', '2');
    setSelect('deliveryZoneId', '1');
    setInput('weight', '5.5');
    setInput('width', '');
    setInput('length', '');
    setInput('height', '20.5');
    setInput('pickupDate', '2026-12-20');
    setInput('pickupTime', '08:30');
    setInput('deliveryDate', '2026-12-20');
    setInput('deliveryTime', '09:15');
    setInput('pickupContactName', '  Pickup Person  ');
    setInput('pickupPhone', ' 082 555 0101 ');
    setInput('pickupAddress', ' 1 Main Road ');
    setInput('pickupNote', '   ');
    setInput('deliveryContactName', ' Delivery Person ');
    setInput('deliveryPhone', ' 082 555 0102 ');
    setInput('deliveryAddress', ' 2 Side Road ');
    setInput('deliveryNote', ' Gate code 4 ');
    setInput('note', ' Fragile ');
    const image = makeFile('box.jpg', 'image/jpeg');
    selectFiles([image]);

    submit();
    const request = ordersPost();
    const body = request.request.body as FormData;
    expect(body).toBeInstanceOf(FormData);
    expect(request.request.headers.has('Content-Type')).toBe(false);
    const orderPart = body.get('order') as Blob;
    expect(orderPart).toBeInstanceOf(Blob);
    expect(orderPart.type).toBe('application/json');
    const parsed = JSON.parse(await orderPart.text()) as CreateClientOrderRequest;
    expect(parsed).toEqual({
      packageTypeId: 2,
      deliveryZoneId: 1,
      weight: 5.5,
      width: null,
      length: null,
      height: 20.5,
      pickupDate: '2026-12-20',
      pickupTime: '08:30',
      deliveryDate: '2026-12-20',
      deliveryTime: '09:15',
      pickupContactName: 'Pickup Person',
      pickupPhone: '082 555 0101',
      pickupAddress: '1 Main Road',
      pickupNote: null,
      deliveryContactName: 'Delivery Person',
      deliveryPhone: '082 555 0102',
      deliveryAddress: '2 Side Road',
      deliveryNote: 'Gate code 4',
      note: 'Fragile',
    });
    const imageParts = body.getAll('images');
    expect(imageParts).toHaveLength(1);
    expect((imageParts[0] as File).name).toBe('box.jpg');

    fixture.detectChanges();
    const submitButton = root.querySelector<HTMLButtonElement>('button[type="submit"]') as HTMLButtonElement;
    expect(submitButton.disabled).toBe(true);
    expect(submitButton.textContent?.trim()).toBe('Creating order…');
    expect(imageInput().disabled).toBe(true);
    expect(
      root.querySelector<HTMLButtonElement>('.image-preview button')?.disabled,
    ).toBe(true);

    submit();
    httpMock.expectNone((second) => second.method === 'POST' && second.url === ORDERS_URL);

    request.flush(createdOrderResponse());
    fixture.detectChanges();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'success', titleText: 'Order created.' }),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/client/orders']);
    expect(submitButton.disabled).toBe(false);
    expect(submitButton.textContent?.trim()).toBe('Create order');
  });

  it('shows a server ProblemDetail error toast and keeps the form after a failed submit', () => {
    createWithOptions();
    fillValid();
    submit();

    const request = ordersPost();
    request.flush(
      { title: 'Bad Request', status: 400, detail: 'No active pricing available' },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'error', titleText: 'No active pricing available' }),
    );
    expect(navigate).not.toHaveBeenCalled();
    expect((control('pickupContactName') as HTMLInputElement).value).toBe('Pickup Person');
    const submitButton = root.querySelector<HTMLButtonElement>('button[type="submit"]') as HTMLButtonElement;
    expect(submitButton.disabled).toBe(false);
    expect(submitButton.textContent?.trim()).toBe('Create order');
  });

  it('uses the fallback error toast when the server error has no detail', () => {
    createWithOptions();
    fillValid();
    submit();

    ordersPost().flush(
      { title: 'Internal Server Error', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Could not create order. Please try again.',
      }),
    );
    expect(navigate).not.toHaveBeenCalled();
  });

  it('skips a component error toast on 401 and lets the interceptor handle the session', () => {
    createWithOptions();
    fillValid();
    submit();

    ordersPost().flush(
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
  });

  it('revokes all preview object URLs when destroyed', () => {
    createWithOptions();
    selectFiles([makeFile('a.jpg', 'image/jpeg'), makeFile('b.png', 'image/png')]);
    expect(previewItems()).toHaveLength(2);

    fixture.destroy();

    expect(revokeObjectURL).toHaveBeenCalledWith('blob:preview-1');
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:preview-2');
  });
});
