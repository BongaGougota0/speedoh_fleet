import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY } from '../../core/auth/auth.models';
import { AuthService } from '../../core/auth/auth.service';
import { ConversationResponse } from '../../core/chat/chat.models';
import { PresenceSocketService } from '../../core/presence/presence-socket.service';
import { PresenceStore } from '../../core/presence/presence.store';
import { DashboardShell } from './dashboard-shell';

const CONVERSATIONS_URL = `${environment.apiBaseUrl}/api/chat/conversations`;
const PRESENCE_TICKETS_URL = `${environment.apiBaseUrl}/api/presence/tickets`;

function conversation(overrides: Partial<ConversationResponse> = {}): ConversationResponse {
  return {
    roomId: 'o42a1d3',
    orderId: 42,
    orderCode: 'SH0042',
    orderStatus: 'successful',
    deliveryStatus: 'pending',
    counterpart: { userId: 3, name: 'Sipho Ndlovu', role: 'driver' },
    lastMessagePreview: 'On my way',
    lastMessageAt: '2026-12-18T14:03:22Z',
    counterpartOnline: true,
    createdAt: '2026-12-18T13:00:00Z',
    ...overrides,
  };
}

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
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [DashboardShell],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fire = vi.mocked(Swal.fire);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify({ ignoreCancelled: true });
  });

  const create = async (
    active: 'orders' | 'fleet' | 'live-tracking' | 'chat' = 'orders',
  ): Promise<void> => {
    fixture = TestBed.createComponent(DashboardShell);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('active', active);
    fixture.detectChanges();
    await fixture.whenStable();
    root = fixture.nativeElement as HTMLElement;
  };

  const chatLink = (): HTMLAnchorElement =>
    root.querySelector<HTMLAnchorElement>('.menu a[href="/chat"]') as HTMLAnchorElement;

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

  it('adds a top-level Chat sidebar link with active state and icon', async () => {
    await create('chat');
    const link = chatLink();
    expect(link).not.toBeNull();
    expect(link.getAttribute('href')).toBe('/chat');
    expect(link.textContent).toContain('Chat');
    expect(link.querySelector('.fa-comments')).not.toBeNull();
    expect(link.classList.contains('active')).toBe(true);
    expect(link.getAttribute('aria-current')).toBe('page');
    expect(submenuLink('Orders').classList.contains('active')).toBe(false);
    expect(submenuLink('Vehicles').classList.contains('active')).toBe(false);
    expect(link.querySelector('.menu-badge')).toBeNull();
  });

  it('shows the live online counterpart badge count and label, hidden at zero', async () => {
    await create('chat');
    const store = TestBed.inject(PresenceStore);
    const presenceSocket = TestBed.inject(PresenceSocketService);
    store.refreshConversations();
    httpMock
      .expectOne((request) => request.method === 'GET' && request.url === CONVERSATIONS_URL)
      .flush([
        conversation({
          roomId: 'o42a1d3',
          counterpart: { userId: 3, name: 'Sipho Ndlovu', role: 'driver' },
        }),
        conversation({
          roomId: 'o43a1d4',
          orderId: 43,
          counterpart: { userId: 4, name: 'Lerato Mokoena', role: 'driver' },
        }),
      ]);

    presenceSocket.applyPresence('ONLINE', '3');
    fixture.detectChanges();
    let badge = chatLink().querySelector<HTMLElement>('.menu-badge');
    expect(badge?.textContent?.trim()).toBe('1');
    expect(badge?.getAttribute('aria-label')).toBe('1 counterpart online');

    presenceSocket.applyPresence('ONLINE', '4');
    fixture.detectChanges();
    badge = chatLink().querySelector<HTMLElement>('.menu-badge');
    expect(badge?.textContent?.trim()).toBe('2');
    expect(badge?.getAttribute('aria-label')).toBe('2 counterparts online');

    presenceSocket.applyPresence('OFFLINE', '3');
    presenceSocket.applyPresence('OFFLINE', '4');
    fixture.detectChanges();
    expect(chatLink().querySelector('.menu-badge')).toBeNull();
  });

  it('does not start the presence socket from the shell itself', async () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    const presenceSocket = TestBed.inject(PresenceSocketService);
    const startSpy = vi.spyOn(presenceSocket, 'start');

    await create();

    expect(startSpy).not.toHaveBeenCalled();
    httpMock.expectNone(PRESENCE_TICKETS_URL);
  });

  it('stops presence before logging out', async () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());
    await create();
    const store = TestBed.inject(PresenceStore);
    const auth = TestBed.inject(AuthService);
    const stopSpy = vi.spyOn(store, 'stop');
    const logoutSpy = vi.spyOn(auth, 'logout');

    (
      root.querySelector<HTMLButtonElement>('button[aria-label="Logout"]') as HTMLButtonElement
    ).click();
    fixture.detectChanges();

    expect(stopSpy).toHaveBeenCalledTimes(1);
    expect(logoutSpy).toHaveBeenCalledTimes(1);
    expect(stopSpy.mock.invocationCallOrder[0]).toBeLessThan(logoutSpy.mock.invocationCallOrder[0]);
  });
});
