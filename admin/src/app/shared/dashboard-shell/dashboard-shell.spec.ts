import { provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { AUTH_TOKEN_STORAGE_KEY } from '../../core/auth/auth.models';
import { AuthService } from '../../core/auth/auth.service';
import { DashboardShell } from './dashboard-shell';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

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
      sub: '1',
      email: 'admin@speedoh.co.za',
      name: 'Nandi Mokoena',
      roles: ['admin'],
      exp: nowSeconds + 3600,
      ...overrides,
    }),
  );
  return `${header}.${payload}.signature`;
}

describe('DashboardShell', () => {
  let fixture: ComponentFixture<DashboardShell>;
  let component: DashboardShell;
  let root: HTMLElement;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: typeof Swal.fire;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [DashboardShell],
      providers: [provideRouter([]), provideHttpClient()],
    }).compileComponents();
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fire = vi.mocked(Swal.fire);
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  const create = async (active: 'orders' | 'fleet' | 'live-tracking' = 'orders'): Promise<void> => {
    fixture = TestBed.createComponent(DashboardShell);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('active', active);
    fixture.detectChanges();
    await fixture.whenStable();
    root = fixture.nativeElement as HTMLElement;
  };

  const details = (): HTMLDetailsElement[] => Array.from(root.querySelectorAll('details'));

  const submenuLink = (label: string): HTMLAnchorElement =>
    Array.from(root.querySelectorAll<HTMLAnchorElement>('.submenu a')).find(
      (link) => link.textContent?.trim() === label,
    ) as HTMLAnchorElement;

  const displayNameText = (): string =>
    root.querySelector('.topbar > span.hide-sm')?.textContent?.trim() ?? '';

  it('should create with the dashboard host class', async () => {
    await create();
    expect(component).toBeTruthy();
    expect(root.classList.contains('dashboard')).toBe(true);
  });

  it('opens and activates Orders for the orders section', async () => {
    await create('orders');
    const [fleetDetails, ordersDetails] = details();
    expect(ordersDetails.open).toBe(true);
    expect(fleetDetails.open).toBe(false);
    const ordersLink = submenuLink('Orders');
    expect(ordersLink.getAttribute('href')).toBe('/orders');
    expect(ordersLink.classList.contains('active')).toBe(true);
    expect(ordersLink.getAttribute('aria-current')).toBe('page');
    const vehiclesLink = submenuLink('Vehicles');
    expect(vehiclesLink.getAttribute('href')).toBe('/fleet');
    expect(vehiclesLink.classList.contains('active')).toBe(false);
    expect(vehiclesLink.getAttribute('aria-current')).toBeNull();
  });

  it('opens and activates Fleet Management for the fleet section', async () => {
    await create('fleet');

    const [fleetDetails, ordersDetails] = details();
    expect(fleetDetails.open).toBe(true);
    expect(ordersDetails.open).toBe(false);
    const vehiclesLink = submenuLink('Vehicles');
    expect(vehiclesLink.classList.contains('active')).toBe(true);
    expect(vehiclesLink.getAttribute('aria-current')).toBe('page');
    const liveTrackingLink = submenuLink('Live tracking');
    expect(liveTrackingLink.getAttribute('href')).toBe('/live-tracking');
    expect(liveTrackingLink.classList.contains('active')).toBe(false);
    expect(liveTrackingLink.getAttribute('aria-current')).toBeNull();
    const ordersLink = submenuLink('Orders');
    expect(ordersLink.classList.contains('active')).toBe(false);
    expect(ordersLink.getAttribute('aria-current')).toBeNull();
  });

  it('opens Fleet Management and activates Live tracking for the live-tracking section', async () => {
    await create('live-tracking');

    const [fleetDetails, ordersDetails] = details();
    expect(fleetDetails.open).toBe(true);
    expect(ordersDetails.open).toBe(false);
    const liveTrackingLink = submenuLink('Live tracking');
    expect(liveTrackingLink.getAttribute('href')).toBe('/live-tracking');
    expect(liveTrackingLink.classList.contains('active')).toBe(true);
    expect(liveTrackingLink.getAttribute('aria-current')).toBe('page');
    expect(liveTrackingLink.querySelector('.fa-map-location-dot')).not.toBeNull();
    const vehiclesLink = submenuLink('Vehicles');
    expect(vehiclesLink.classList.contains('active')).toBe(false);
    expect(vehiclesLink.getAttribute('aria-current')).toBeNull();
    const ordersLink = submenuLink('Orders');
    expect(ordersLink.classList.contains('active')).toBe(false);
    expect(ordersLink.getAttribute('aria-current')).toBeNull();
  });

  it('renders the nav toggle, sidebar brand, topbar controls, logout button and content area', async () => {
    await create();
    const toggle = root.querySelector('#nav-toggle') as HTMLInputElement | null;
    expect(toggle?.type).toBe('checkbox');
    expect(root.querySelector('label[for="nav-toggle"]')).not.toBeNull();
    expect(root.querySelector('.sidebar .brand')?.textContent).toContain('Speedoh Admin');
    expect(root.querySelector('select[aria-label="Language"]')).not.toBeNull();
    expect(displayNameText()).toBe('Admin Account');
    const logout = root.querySelector<HTMLButtonElement>('button[aria-label="Logout"]');
    expect(logout).not.toBeNull();
    expect(logout?.textContent).toContain('Logout');
    expect(root.querySelector('.avatar')).not.toBeNull();
    expect(root.querySelector('main.content')).not.toBeNull();
  });

  it('displays the authenticated user name in the topbar', async () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken({ name: 'Nandi Mokoena' }));
    await create();
    expect(displayNameText()).toBe('Nandi Mokoena');
  });

  it('falls back to the email when the user name is blank', async () => {
    localStorage.setItem(
      AUTH_TOKEN_STORAGE_KEY,
      makeToken({ name: '   ', email: 'admin@speedoh.co.za' }),
    );
    await create();
    expect(displayNameText()).toBe('admin@speedoh.co.za');
  });

  it('falls back to Admin Account when no user is authenticated', async () => {
    await create();
    expect(displayNameText()).toBe('Admin Account');
  });

  it('logs out, shows the logout toast and navigates to /login', async () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    await create();
    const auth = TestBed.inject(AuthService);
    const logoutSpy = vi.spyOn(auth, 'logout');

    const button = root.querySelector<HTMLButtonElement>(
      'button[aria-label="Logout"]',
    ) as HTMLButtonElement;
    button.click();
    fixture.detectChanges();

    expect(logoutSpy).toHaveBeenCalledTimes(1);
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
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
});
