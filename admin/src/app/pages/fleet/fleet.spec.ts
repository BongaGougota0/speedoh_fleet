import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { NEVER } from 'rxjs';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../environments/environment';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { CarMake, Driver, PackageType, VehicleResponse } from '../../core/fleet/fleet.models';
import { FleetService } from '../../core/fleet/fleet.service';
import { Fleet } from './fleet';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const API = environment.apiBaseUrl;
const VEHICLES_URL = `${API}/api/vehicles`;
const MAKES_URL = `${API}/api/car-makes`;
const DRIVERS_URL = `${API}/api/drivers`;
const PACKAGE_TYPES_URL = `${API}/api/package-types`;

const makes: CarMake[] = [
  {
    id: 1,
    name: 'Toyota',
    models: [
      { id: 10, name: 'Corolla' },
      { id: 11, name: 'Hilux' },
    ],
  },
  {
    id: 2,
    name: 'Ford',
    models: [{ id: 20, name: 'Ranger' }],
  },
];

const drivers: Driver[] = [
  { id: 1, name: 'Sipho Ndlovu' },
  { id: 2, name: 'Lerato Mokoena' },
];

const packageTypes: PackageType[] = [
  { id: 5, name: 'Standard' },
  { id: 6, name: 'Express' },
];

function vehicle(overrides: Partial<VehicleResponse> = {}): VehicleResponse {
  return {
    id: 1,
    regNo: 'GP1234',
    color: 'White',
    isActive: true,
    verified: true,
    carModelId: 10,
    carModelName: 'Corolla',
    carMakeId: 1,
    carMakeName: 'Toyota',
    driverId: 1,
    driverName: 'Sipho Ndlovu',
    packageTypeId: 5,
    packageTypeName: 'Standard',
    createdAt: '2026-02-01T08:00:00',
    updatedAt: null,
    ...overrides,
  };
}

interface OptionOverrides {
  makes?: CarMake[];
  drivers?: Driver[];
  packageTypes?: PackageType[];
}

describe('Fleet', () => {
  let fixture: ComponentFixture<Fleet>;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: typeof Swal.fire;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [Fleet],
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
    httpMock.verify();
  });

  const create = (): void => {
    fixture = TestBed.createComponent(Fleet);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  };

  const dialog = (): HTMLDialogElement => root.querySelector('#vehicle-modal') as HTMLDialogElement;

  const field = (name: string): HTMLInputElement | HTMLSelectElement =>
    dialog().querySelector(`[name="${name}"]`) as HTMLInputElement | HTMLSelectElement;

  const optionTexts = (name: string): string[] =>
    Array.from(field(name).querySelectorAll('option')).map((option) =>
      (option.textContent ?? '').trim(),
    );

  const initialRequests = () => ({
    vehicles: httpMock.expectOne((req) => req.method === 'GET' && req.url === VEHICLES_URL),
    makes: httpMock.expectOne((req) => req.method === 'GET' && req.url === MAKES_URL),
    drivers: httpMock.expectOne((req) => req.method === 'GET' && req.url === DRIVERS_URL),
    packageTypes: httpMock.expectOne(
      (req) => req.method === 'GET' && req.url === PACKAGE_TYPES_URL,
    ),
  });

  const flushOptions = (
    requests: ReturnType<typeof initialRequests>,
    overrides: OptionOverrides = {},
  ): void => {
    requests.makes.flush(overrides.makes ?? makes);
    requests.drivers.flush(overrides.drivers ?? drivers);
    requests.packageTypes.flush(overrides.packageTypes ?? packageTypes);
  };

  const flushInitial = (
    vehicles: VehicleResponse[] = [vehicle()],
    options: OptionOverrides = {},
  ): void => {
    const requests = initialRequests();
    requests.vehicles.flush(vehicles);
    flushOptions(requests, options);
    fixture.detectChanges();
  };

  const stubDialog = () => {
    const showModal = vi.fn();
    const close = vi.fn();
    dialog().showModal = showModal;
    dialog().close = close;
    return { showModal, close };
  };

  const openModal = (): void => {
    root.querySelector<HTMLButtonElement>('button[command="show-modal"]')?.click();
    fixture.detectChanges();
  };

  const closeButtons = (): HTMLButtonElement[] =>
    Array.from(dialog().querySelectorAll<HTMLButtonElement>('button[command="close"]'));

  const typeInto = (name: string, value: string): void => {
    const input = field(name) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  };

  const setValue = (name: string, value: string): void => {
    const select = field(name);
    select.value = value;
    select.dispatchEvent(new Event('change', { bubbles: true }));
    fixture.detectChanges();
  };

  const setChecked = (name: string, checked: boolean): void => {
    const input = field(name) as HTMLInputElement;
    input.checked = checked;
    input.dispatchEvent(new Event('change', { bubbles: true }));
    fixture.detectChanges();
  };

  const fillValidForm = (values: {
    regNo: string;
    color?: string;
    make?: string;
    model?: string;
    driver?: string;
    packageType?: string;
  }): void => {
    typeInto('regNo', values.regNo);
    setValue('carMakeId', values.make ?? '1');
    setValue('carModelId', values.model ?? '10');
    setValue('driverId', values.driver ?? '1');
    if (values.color !== undefined) typeInto('color', values.color);
    if (values.packageType !== undefined) setValue('packageTypeId', values.packageType);
  };

  const submitForm = (): Event => {
    const form = dialog().querySelector('form') as HTMLFormElement;
    const event = new Event('submit', { bubbles: true, cancelable: true });
    form.dispatchEvent(event);
    return event;
  };

  const submitButton = (): HTMLButtonElement =>
    dialog().querySelector<HTMLButtonElement>('button[type="submit"]') as HTMLButtonElement;

  const normalizedText = (element: Element | null | undefined): string =>
    (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

  it('loads vehicles and reference data in parallel and renders the vehicle table', () => {
    create();
    expect(root.querySelector('[role="status"]')?.textContent).toContain('Loading vehicles…');

    const requests = initialRequests();
    expect(requests.vehicles.request.headers.has('Authorization')).toBe(false);
    requests.vehicles.flush([
      vehicle(),
      vehicle({
        id: 2,
        regNo: 'CA999',
        color: null,
        isActive: false,
        verified: false,
        carMakeId: 2,
        carMakeName: 'Ford',
        carModelId: 20,
        carModelName: 'Ranger',
        driverId: 2,
        driverName: null,
        packageTypeId: null,
        packageTypeName: null,
      }),
    ]);
    flushOptions(requests);
    fixture.detectChanges();

    expect(root.querySelector('[role="status"]')).toBeNull();
    const headers = Array.from(root.querySelectorAll('thead th')).map((th) =>
      (th.textContent ?? '').trim(),
    );
    expect(headers).toEqual([
      'Registration',
      'Make',
      'Model',
      'Driver',
      'Package type',
      'Colour',
      'Active',
      'Verified',
    ]);
    const rows = Array.from(root.querySelectorAll<HTMLTableRowElement>('tbody tr'));
    expect(rows).toHaveLength(2);
    expect(Array.from(rows[0].querySelectorAll('td')).map(normalizedText)).toEqual([
      'GP1234',
      'Toyota',
      'Corolla',
      'Sipho Ndlovu',
      'Standard',
      'White',
      'Active',
      'Verified',
    ]);
    expect(Array.from(rows[1].querySelectorAll('td')).map(normalizedText)).toEqual([
      'CA999',
      'Ford',
      'Ranger',
      '—',
      '—',
      '—',
      'Inactive',
      'Unverified',
    ]);
    expect(root.querySelectorAll('tbody button')).toHaveLength(0);
  });

  it('renders the existing empty state when there are no vehicles', () => {
    create();
    const requests = initialRequests();
    requests.vehicles.flush([]);
    flushOptions(requests);
    fixture.detectChanges();

    expect(root.querySelector('.card.empty')?.textContent).toContain(
      'No vehicles yet. Add your first vehicle to build your fleet.',
    );
    expect(root.querySelector('table')).toBeNull();
  });

  it('shows inline error and error toast with detail on vehicle load failure, and retries', () => {
    create();
    const requests = initialRequests();
    requests.vehicles.flush(
      { title: 'Internal Server Error', status: 500, detail: 'Vehicles unavailable' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    flushOptions(requests);
    fixture.detectChanges();

    const alert = root.querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('Could not load vehicles.');
    expect(alert?.querySelector('button')?.textContent?.trim()).toBe('Retry');
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'error',
        titleText: 'Vehicles unavailable',
      }),
    );

    (alert?.querySelector('button') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(root.querySelector('[role="status"]')?.textContent).toContain('Loading vehicles…');
    const retryRequest = httpMock.expectOne(
      (req) => req.method === 'GET' && req.url === VEHICLES_URL,
    );
    retryRequest.flush([vehicle()]);
    fixture.detectChanges();

    expect(root.querySelector('[role="alert"]')).toBeNull();
    expect(root.querySelectorAll('tbody tr')).toHaveLength(1);
  });

  it('uses the fallback error toast when vehicle load fails without a detail', () => {
    create();
    const requests = initialRequests();
    requests.vehicles.flush(
      { title: 'Internal Server Error', status: 500 },
      { status: 500, statusText: 'Internal Server Error' },
    );
    flushOptions(requests);
    fixture.detectChanges();

    expect(root.querySelector('[role="alert"]')?.textContent).toContain('Could not load vehicles.');
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Could not load vehicles. Please try again.',
      }),
    );
  });

  it('shows one error toast and disables the option selects when reference data fails', () => {
    create();
    const requests = initialRequests();
    requests.vehicles.flush([]);
    requests.makes.flush({ detail: 'boom' }, { status: 500, statusText: 'Internal Server Error' });
    requests.drivers.flush(
      { detail: 'boom' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    requests.packageTypes.flush(
      { detail: 'boom' },
      { status: 500, statusText: 'Internal Server Error' },
    );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'error',
        titleText: 'Could not load form options.',
      }),
    );
    expect(optionTexts('carMakeId')).toEqual(['Select…']);
    expect(optionTexts('carModelId')).toEqual(['Select…']);
    expect(optionTexts('driverId')).toEqual(['Select…']);
    expect(optionTexts('packageTypeId')).toEqual(['None']);
    expect(field('carMakeId').disabled).toBe(true);
    expect(field('carModelId').disabled).toBe(true);
    expect(field('driverId').disabled).toBe(true);
    expect(field('packageTypeId').disabled).toBe(true);
    expect(root.querySelector('.empty')).not.toBeNull();
  });

  it('does not add a duplicate option toast when reference data requests return 401', () => {
    create();
    const requests = initialRequests();
    requests.vehicles.flush([]);
    requests.makes.flush(
      { detail: 'Invalid or expired token' },
      { status: 401, statusText: 'Unauthorized' },
    );
    requests.drivers.flush(
      { detail: 'Invalid or expired token' },
      { status: 401, statusText: 'Unauthorized' },
    );
    requests.packageTypes.flush(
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
    expect(field('carMakeId').disabled).toBe(true);
    expect(field('driverId').disabled).toBe(true);
    expect(field('packageTypeId').disabled).toBe(true);
  });

  it('renders the Add vehicle modal with exactly the eight backend-aligned fields', () => {
    create();
    flushInitial([], undefined);

    expect(dialog()).not.toBeNull();
    expect(dialog().getAttribute('aria-labelledby')).toBe('vehicle-title');
    expect(dialog().querySelector('#vehicle-title')?.textContent?.trim()).toBe('Add vehicle');

    const fieldNames = Array.from(dialog().querySelectorAll('[name]')).map((element) =>
      element.getAttribute('name'),
    );
    expect(fieldNames).toEqual([
      'regNo',
      'carMakeId',
      'carModelId',
      'driverId',
      'packageTypeId',
      'color',
      'isActive',
      'verified',
    ]);

    const regNo = field('regNo');
    expect(regNo.tagName).toBe('INPUT');
    expect(regNo.getAttribute('type')).toBe('text');
    expect(regNo.hasAttribute('required')).toBe(true);
    expect(regNo.getAttribute('maxlength')).toBe('15');
    expect(regNo.getAttribute('autocomplete')).toBe('off');
    expect(regNo.hasAttribute('autofocus')).toBe(true);

    for (const name of ['carMakeId', 'carModelId', 'driverId']) {
      expect(field(name).tagName).toBe('SELECT');
      expect(field(name).hasAttribute('required')).toBe(true);
    }
    expect(optionTexts('carMakeId')).toEqual(['Select…', 'Toyota', 'Ford']);
    expect(optionTexts('carModelId')).toEqual(['Select…']);
    expect(optionTexts('driverId')).toEqual(['Select…', 'Sipho Ndlovu', 'Lerato Mokoena']);
    expect(optionTexts('packageTypeId')).toEqual(['None', 'Standard', 'Express']);
    expect(field('packageTypeId').hasAttribute('required')).toBe(false);

    const color = field('color') as HTMLInputElement;
    expect(color.type).toBe('text');
    expect(color.hasAttribute('required')).toBe(false);
    const isActive = field('isActive') as HTMLInputElement;
    expect(isActive.type).toBe('checkbox');
    expect(isActive.checked).toBe(true);
    const verified = field('verified') as HTMLInputElement;
    expect(verified.type).toBe('checkbox');
    expect(verified.checked).toBe(false);

    expect(dialog().querySelector('textarea')).toBeNull();
    expect(dialog().querySelector('input[type="file"]')).toBeNull();

    const form = dialog().querySelector('form') as HTMLFormElement;
    expect(form.getAttribute('method')).toBe('dialog');
    expect(form.hasAttribute('novalidate')).toBe(true);
    const buttons = closeButtons();
    expect(buttons).toHaveLength(2);
    for (const button of buttons) {
      expect(button.getAttribute('commandfor')).toBe('vehicle-modal');
      expect(button.getAttribute('type')).toBe('button');
    }
    expect(buttons.some((button) => button.getAttribute('aria-label') === 'Close')).toBe(true);
    expect(buttons.some((button) => (button.textContent ?? '').trim() === 'Cancel')).toBe(true);

    const openButton = root.querySelector<HTMLButtonElement>('button[command="show-modal"]');
    expect(openButton?.getAttribute('commandfor')).toBe('vehicle-modal');
    expect(openButton?.textContent).toContain('Add vehicle');
    expect(submitButton().textContent?.trim()).toBe('Add vehicle');
  });

  it('resets to fresh defaults when opening, canceling, or closing the modal', () => {
    create();
    flushInitial([], undefined);
    const { showModal, close } = stubDialog();
    openModal();

    expect(showModal).toHaveBeenCalledTimes(1);
    expect((field('regNo') as HTMLInputElement).value).toBe('');
    expect((field('isActive') as HTMLInputElement).checked).toBe(true);
    expect((field('verified') as HTMLInputElement).checked).toBe(false);
    expect(field('carModelId').disabled).toBe(true);

    typeInto('regNo', 'CA12345');
    setValue('carMakeId', '1');
    setValue('carModelId', '10');
    setChecked('isActive', false);
    setChecked('verified', true);
    expect((field('regNo') as HTMLInputElement).value).toBe('CA12345');
    expect(field('carModelId').disabled).toBe(false);

    openModal();
    expect(showModal).toHaveBeenCalledTimes(2);
    expect((field('regNo') as HTMLInputElement).value).toBe('');
    expect(field('carMakeId').value).toBe('');
    expect(field('carModelId').value).toBe('');
    expect(field('carModelId').disabled).toBe(true);
    expect((field('isActive') as HTMLInputElement).checked).toBe(true);
    expect((field('verified') as HTMLInputElement).checked).toBe(false);

    typeInto('regNo', 'GP999');
    setChecked('isActive', false);
    const cancel = closeButtons().find(
      (button) => (button.textContent ?? '').trim() === 'Cancel',
    ) as HTMLButtonElement;
    cancel.click();
    fixture.detectChanges();
    expect(close).toHaveBeenCalledTimes(1);
    expect((field('regNo') as HTMLInputElement).value).toBe('');
    expect((field('isActive') as HTMLInputElement).checked).toBe(true);

    typeInto('regNo', 'FS555');
    dialog().dispatchEvent(new Event('close'));
    fixture.detectChanges();
    expect((field('regNo') as HTMLInputElement).value).toBe('');
  });

  it('blocks invalid submissions with inline errors and never posts', () => {
    create();
    flushInitial([], undefined);
    const { showModal, close } = stubDialog();
    openModal();
    expect(showModal).toHaveBeenCalledTimes(1);

    const event = submitForm();
    fixture.detectChanges();

    expect(event.defaultPrevented).toBe(true);
    expect(close).not.toHaveBeenCalled();
    httpMock.expectNone((req) => req.method === 'POST' && req.url === VEHICLES_URL);
    const errors = Array.from(dialog().querySelectorAll('.field-error')).map((element) =>
      (element.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );
    expect(errors).toContain('Registration number is required.');
    expect(errors).toContain('Make is required.');
    expect(errors).toContain('Driver is required.');
    expect(submitButton().disabled).toBe(false);
  });

  it('cascades car make selection to models and clears model when make changes or clears', () => {
    create();
    flushInitial([], undefined);
    stubDialog();
    openModal();

    expect(field('carModelId').disabled).toBe(true);
    setValue('carMakeId', '1');
    expect(optionTexts('carModelId')).toEqual(['Select…', 'Corolla', 'Hilux']);
    expect(field('carModelId').disabled).toBe(false);

    setValue('carModelId', '11');
    expect(field('carModelId').value).toBe('11');

    setValue('carMakeId', '2');
    expect(field('carModelId').value).toBe('');
    expect(field('carModelId').disabled).toBe(false);
    expect(optionTexts('carModelId')).toEqual(['Select…', 'Ranger']);

    setValue('carModelId', '20');
    setValue('carMakeId', '');
    expect(field('carModelId').value).toBe('');
    expect(field('carModelId').disabled).toBe(true);
    expect(optionTexts('carModelId')).toEqual(['Select…']);
  });

  it('submits the exact trimmed CreateVehicleRequest payload and disables the button while pending', () => {
    create();
    flushInitial([], undefined);
    const fleetService = TestBed.inject(FleetService);
    const createSpy = vi.spyOn(fleetService, 'createVehicle').mockReturnValue(NEVER);
    stubDialog();
    openModal();
    fillValidForm({
      regNo: '  CA12345  ',
      color: '  Blue  ',
      make: '1',
      model: '11',
      driver: '2',
      packageType: '6',
    });
    setChecked('isActive', false);
    setChecked('verified', true);

    submitForm();
    fixture.detectChanges();

    expect(createSpy).toHaveBeenCalledTimes(1);
    expect(createSpy).toHaveBeenCalledWith({
      regNo: 'CA12345',
      color: 'Blue',
      carModelId: 11,
      driverId: 2,
      packageTypeId: 6,
      isActive: false,
      verified: true,
    });
    expect(submitButton().disabled).toBe(true);
    expect(submitButton().textContent?.trim()).toBe('Adding…');
  });

  it('maps blank color and package type to null in the payload', () => {
    create();
    flushInitial([], undefined);
    const fleetService = TestBed.inject(FleetService);
    const createSpy = vi.spyOn(fleetService, 'createVehicle').mockReturnValue(NEVER);
    stubDialog();
    openModal();
    fillValidForm({
      regNo: 'GP999',
      color: '   ',
      make: '1',
      model: '10',
      driver: '1',
      packageType: '',
    });

    submitForm();

    expect(createSpy).toHaveBeenCalledWith({
      regNo: 'GP999',
      color: null,
      carModelId: 10,
      driverId: 1,
      packageTypeId: null,
      isActive: true,
      verified: false,
    });
  });

  it('closes and resets the modal, shows the success toast and refetches vehicles after create', () => {
    create();
    flushInitial([], undefined);
    const { close } = stubDialog();
    openModal();
    fillValidForm({
      regNo: 'CA12345',
      color: 'Blue',
      make: '1',
      model: '10',
      driver: '1',
    });

    submitForm();
    fixture.detectChanges();
    const post = httpMock.expectOne((req) => req.method === 'POST' && req.url === VEHICLES_URL);
    expect(post.request.body).toEqual({
      regNo: 'CA12345',
      color: 'Blue',
      carModelId: 10,
      driverId: 1,
      packageTypeId: null,
      isActive: true,
      verified: false,
    });
    expect(submitButton().disabled).toBe(true);
    expect(submitButton().textContent?.trim()).toBe('Adding…');

    post.flush(vehicle({ regNo: 'CA12345', color: 'Blue' }), {
      status: 201,
      statusText: 'Created',
    });
    fixture.detectChanges();

    expect(close).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'success',
        titleText: 'Vehicle added.',
      }),
    );
    expect((field('regNo') as HTMLInputElement).value).toBe('');
    expect((field('isActive') as HTMLInputElement).checked).toBe(true);
    expect((field('verified') as HTMLInputElement).checked).toBe(false);
    expect(field('carModelId').disabled).toBe(true);
    expect(root.querySelector('[role="status"]')?.textContent).toContain('Loading vehicles…');

    const refetch = httpMock.expectOne((req) => req.method === 'GET' && req.url === VEHICLES_URL);
    refetch.flush([vehicle({ regNo: 'CA12345', color: 'Blue' })]);
    fixture.detectChanges();

    expect(normalizedText(root.querySelector('tbody tr'))).toContain('CA12345');
  });

  it('keeps the modal open with values and shows the ProblemDetail detail on create failure', () => {
    create();
    flushInitial([], undefined);
    const { close } = stubDialog();
    openModal();
    fillValidForm({
      regNo: 'CA12345',
      make: '1',
      model: '10',
      driver: '1',
    });
    submitForm();
    fixture.detectChanges();
    httpMock
      .expectOne((req) => req.method === 'POST' && req.url === VEHICLES_URL)
      .flush(
        {
          title: 'Conflict',
          status: 409,
          detail: 'A vehicle with this registration number already exists.',
        },
        { status: 409, statusText: 'Conflict' },
      );
    fixture.detectChanges();

    expect(close).not.toHaveBeenCalled();
    expect((field('regNo') as HTMLInputElement).value).toBe('CA12345');
    expect(field('carMakeId').value).toBe('1');
    expect(field('carModelId').value).toBe('10');
    expect(submitButton().disabled).toBe(false);
    expect(submitButton().textContent?.trim()).toBe('Add vehicle');
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'error',
        titleText: 'A vehicle with this registration number already exists.',
      }),
    );
    httpMock.expectNone((req) => req.method === 'GET' && req.url === VEHICLES_URL);
  });

  it('shows the fallback error toast when vehicle creation fails without a detail', () => {
    create();
    flushInitial([], undefined);
    const { close } = stubDialog();
    openModal();
    fillValidForm({
      regNo: 'CA12345',
      make: '1',
      model: '10',
      driver: '1',
    });
    submitForm();
    httpMock
      .expectOne((req) => req.method === 'POST' && req.url === VEHICLES_URL)
      .flush(
        { title: 'Internal Server Error', status: 500 },
        { status: 500, statusText: 'Internal Server Error' },
      );
    fixture.detectChanges();

    expect(close).not.toHaveBeenCalled();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Could not add vehicle. Please try again.',
      }),
    );
    expect(submitButton().disabled).toBe(false);
    expect((field('regNo') as HTMLInputElement).value).toBe('CA12345');
  });

  it('shows the fallback error toast on network failure during create', () => {
    create();
    flushInitial([], undefined);
    const { close } = stubDialog();
    openModal();
    fillValidForm({
      regNo: 'CA12345',
      make: '1',
      model: '10',
      driver: '1',
    });
    submitForm();
    httpMock
      .expectOne((req) => req.method === 'POST' && req.url === VEHICLES_URL)
      .error(new ProgressEvent('error'));
    fixture.detectChanges();

    expect(close).not.toHaveBeenCalled();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Could not add vehicle. Please try again.',
      }),
    );
    expect(submitButton().disabled).toBe(false);
    expect((field('regNo') as HTMLInputElement).value).toBe('CA12345');
  });

  it('relies on the interceptor for 401 create responses without a component error toast', () => {
    create();
    flushInitial([], undefined);
    const { close } = stubDialog();
    openModal();
    fillValidForm({
      regNo: 'CA12345',
      make: '1',
      model: '10',
      driver: '1',
    });
    submitForm();
    httpMock
      .expectOne((req) => req.method === 'POST' && req.url === VEHICLES_URL)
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
    expect(navigate).toHaveBeenCalledWith(['/login']);
    expect(submitButton().disabled).toBe(false);
    expect((field('regNo') as HTMLInputElement).value).toBe('CA12345');
  });

  it('preserves command/commandfor fallback behavior and cleans up listeners on destroy', () => {
    create();
    flushInitial([], undefined);
    expect('commandForElement' in HTMLButtonElement.prototype).toBe(false);
    const { showModal, close } = stubDialog();
    const openButton = root.querySelector<HTMLButtonElement>(
      'button[command="show-modal"]',
    ) as HTMLButtonElement;
    const buttons = closeButtons();
    const closeButton = buttons.find(
      (button) => button.getAttribute('aria-label') === 'Close',
    ) as HTMLButtonElement;
    const cancelButton = buttons.find(
      (button) => (button.textContent ?? '').trim() === 'Cancel',
    ) as HTMLButtonElement;

    openButton.click();
    expect(showModal).toHaveBeenCalledTimes(1);
    expect(close).not.toHaveBeenCalled();

    typeInto('regNo', 'CA12345');
    closeButton.click();
    fixture.detectChanges();
    expect(close).toHaveBeenCalledTimes(1);
    expect((field('regNo') as HTMLInputElement).value).toBe('');

    typeInto('regNo', 'GP123');
    cancelButton.click();
    fixture.detectChanges();
    expect(close).toHaveBeenCalledTimes(2);
    expect((field('regNo') as HTMLInputElement).value).toBe('');

    fixture.destroy();
    openButton.click();
    closeButton.click();
    cancelButton.click();
    expect(showModal).toHaveBeenCalledTimes(1);
    expect(close).toHaveBeenCalledTimes(2);
  });
});
