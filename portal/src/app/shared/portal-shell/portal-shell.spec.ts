import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from '../../core/auth/auth.models';
import { AuthService } from '../../core/auth/auth.service';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { PortalShell, PortalShellSection } from './portal-shell';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

const LOCATION_URL = `${environment.apiBaseUrl}/api/driver/location`;

function base64UrlEncode(value: string): string {
  const bytes = new TextEncoder().encode(value);
  let binary = '';
  bytes.forEach((byte) => {
    binary += String.fromCharCode(byte);
  });
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function makeToken(overrides: Record<string, unknown> = {}): string {
  const nowSeconds = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const payload = base64UrlEncode(
    JSON.stringify({
      sub: '7',
      email: 'lerato@speedoh.co.za',
      name: 'Lerato Mokoena',
      roles: ['driver'],
      exp: nowSeconds + 3600,
      ...overrides,
    }),
  );
  return `${header}.${payload}.signature`;
}

describe('PortalShell', () => {
  let fixture: ComponentFixture<PortalShell>;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: typeof Swal.fire;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [PortalShell],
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

  const create = async (role: 'client' | 'driver', active: PortalShellSection): Promise<void> => {
    fixture = TestBed.createComponent(PortalShell);
    fixture.componentRef.setInput('role', role);
    fixture.componentRef.setInput('active', active);
    fixture.detectChanges();
    await fixture.whenStable();
    root = fixture.nativeElement as HTMLElement;
  };

  const navLink = (label: string): HTMLAnchorElement =>
    Array.from(root.querySelectorAll<HTMLAnchorElement>('.menu a')).find(
      (link) => (link.textContent ?? '').replace(/\s+/g, ' ').trim() === label,
    ) as HTMLAnchorElement;

  const displayNameText = (): string =>
    (root.querySelector('.topbar > span.hide-sm')?.textContent ?? '').trim();

  it('renders client branding, navigation, active state and fallback account name', async () => {
    await create('client', 'client-orders');

    expect(root.classList.contains('dashboard')).toBe(true);
    const brand = root.querySelector('.sidebar .brand')?.textContent ?? '';
    expect(brand).toContain('Speedoh Client');
    expect(brand).toContain('Portal');
    const links = Array.from(root.querySelectorAll<HTMLAnchorElement>('.menu a'));
    expect(links).toHaveLength(2);
    const historyLink = navLink('Order history');
    expect(historyLink.getAttribute('href')).toBe('/client/orders');
    expect(historyLink.classList.contains('active')).toBe(true);
    expect(historyLink.getAttribute('aria-current')).toBe('page');
    const newOrderLink = navLink('New order');
    expect(newOrderLink.getAttribute('href')).toBe('/client/orders/new');
    expect(newOrderLink.classList.contains('active')).toBe(false);
    expect(newOrderLink.getAttribute('aria-current')).toBeNull();
    expect(root.querySelector('select[aria-label="Language"]')).toBeNull();
    expect(displayNameText()).toBe('Client Account');
    expect(root.querySelector('button[aria-label="Logout"]')).not.toBeNull();
  });

  it('activates New order for the client new-order section', async () => {
    await create('client', 'client-new-order');

    expect(navLink('Order history').classList.contains('active')).toBe(false);
    expect(navLink('New order').classList.contains('active')).toBe(true);
    expect(navLink('New order').getAttribute('aria-current')).toBe('page');
  });

  it('renders driver branding and navigation with the active section', async () => {
    await create('driver', 'driver-deliveries');

    const brand = root.querySelector('.sidebar .brand')?.textContent ?? '';
    expect(brand).toContain('Speedoh Driver');
    expect(brand).toContain('Portal');
    const links = Array.from(root.querySelectorAll<HTMLAnchorElement>('.menu a'));
    expect(links).toHaveLength(2);
    const deliveries = navLink('Deliveries');
    expect(deliveries.getAttribute('href')).toBe('/driver/deliveries');
    expect(deliveries.classList.contains('active')).toBe(true);
    expect(deliveries.getAttribute('aria-current')).toBe('page');
    const chat = navLink('Chat');
    expect(chat.getAttribute('href')).toBe('/driver/chat');
    expect(chat.classList.contains('active')).toBe(false);
    expect(chat.getAttribute('aria-current')).toBeNull();
    expect(displayNameText()).toBe('Driver Account');
  });

  it('activates Chat for the driver chat section', async () => {
    await create('driver', 'driver-chat');

    expect(navLink('Deliveries').classList.contains('active')).toBe(false);
    expect(navLink('Chat').classList.contains('active')).toBe(true);
    expect(navLink('Chat').getAttribute('aria-current')).toBe('page');
  });

  it('displays the authenticated user name in the topbar', async () => {
    localStorage.setItem(
      AUTH_TOKEN_STORAGE_KEY,
      makeToken({ name: 'Lerato Mokoena', email: 'lerato@speedoh.co.za' }),
    );
    await create('driver', 'driver-deliveries');
    expect(displayNameText()).toBe('Lerato Mokoena');
  });

  it('falls back to the email when the user name is blank', async () => {
    localStorage.setItem(
      AUTH_TOKEN_STORAGE_KEY,
      makeToken({ name: '   ', email: 'driver@speedoh.co.za' }),
    );
    await create('driver', 'driver-deliveries');
    expect(displayNameText()).toBe('driver@speedoh.co.za');
  });

  it('logs a client out without calling the driver location endpoint', async () => {
    localStorage.setItem(
      AUTH_TOKEN_STORAGE_KEY,
      makeToken({ roles: ['customer'], name: 'Client User' }),
    );
    await create('client', 'client-orders');
    const auth = TestBed.inject(AuthService);

    const button = root.querySelector<HTMLButtonElement>(
      'button[aria-label="Logout"]',
    ) as HTMLButtonElement;
    button.click();
    fixture.detectChanges();

    httpMock.expectNone(() => true);
    expect(auth.token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        position: 'top-end',
        icon: 'info',
        titleText: 'You have been logged out.',
        showConfirmButton: false,
        timerProgressBar: true,
      }),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('sends DELETE /api/driver/location with the auth header before logging a driver out', async () => {
    const token = makeToken();
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, token);
    await create('driver', 'driver-deliveries');
    const auth = TestBed.inject(AuthService);

    const button = root.querySelector<HTMLButtonElement>(
      'button[aria-label="Logout"]',
    ) as HTMLButtonElement;
    button.click();
    fixture.detectChanges();

    const request = httpMock.expectOne(
      (req) => req.method === 'DELETE' && req.url === LOCATION_URL,
    );
    expect(request.request.headers.get('Authorization')).toBe(`Bearer ${token}`);
    request.flush(null, { status: 204, statusText: 'No Content' });

    expect(auth.token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'info', titleText: 'You have been logged out.' }),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });

  it('still logs a driver out when the offline DELETE fails', async () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    await create('driver', 'driver-deliveries');
    const auth = TestBed.inject(AuthService);

    const button = root.querySelector<HTMLButtonElement>(
      'button[aria-label="Logout"]',
    ) as HTMLButtonElement;
    button.click();
    fixture.detectChanges();

    const request = httpMock.expectOne(
      (req) => req.method === 'DELETE' && req.url === LOCATION_URL,
    );
    request.error(new ProgressEvent('error'));

    expect(auth.token()).toBeNull();
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ icon: 'info', titleText: 'You have been logged out.' }),
    );
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });
});
