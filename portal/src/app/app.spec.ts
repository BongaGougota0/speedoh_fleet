import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { App } from './app';
import { routes } from './app.routes';
import { authGuard } from './core/auth/auth.guard';
import { customerRoleGuard, driverRoleGuard } from './core/auth/role.guard';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

describe('App', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter([])],
    }).compileComponents();
  });

  it('should create the app', () => {
    const fixture = TestBed.createComponent(App);
    const app = fixture.componentInstance;
    expect(app).toBeTruthy();
  });

  it('should render the router outlet', async () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('router-outlet')).not.toBeNull();
  });

  it('should configure the expected routes and titles', () => {
    expect(routes.map((route) => route.path)).toEqual([
      '',
      'login',
      'client/orders/new',
      'client/orders',
      'driver',
      '**',
    ]);
    expect(routes.find((route) => route.path === '')?.redirectTo).toBe('/login');
    expect(routes.find((route) => route.path === '')?.pathMatch).toBe('full');
    expect(routes.find((route) => route.path === 'login')?.title).toBe(
      'Log in | Speedoh Portal',
    );
    expect(routes.find((route) => route.path === 'client/orders/new')?.title).toBe(
      'New order | Speedoh Client',
    );
    expect(routes.find((route) => route.path === 'client/orders')?.title).toBe(
      'Order history | Speedoh Client',
    );
    expect(routes.find((route) => route.path === '**')?.redirectTo).toBe('/login');
  });

  it('should configure the driver area with nested deliveries and chat routes', () => {
    const driverRoute = routes.find((route) => route.path === 'driver');
    expect(driverRoute?.children?.map((route) => route.path)).toEqual([
      '',
      'deliveries',
      'chat',
    ]);
    const indexRoute = driverRoute?.children?.find((route) => route.path === '');
    expect(indexRoute?.pathMatch).toBe('full');
    expect(indexRoute?.redirectTo).toBe('deliveries');
    const deliveries = driverRoute?.children?.find((route) => route.path === 'deliveries');
    expect(deliveries?.title).toBe('Deliveries | Speedoh Driver');
    const chat = driverRoute?.children?.find((route) => route.path === 'chat');
    expect(chat?.title).toBe('Chat | Speedoh Driver');
    expect(deliveries?.canActivate).toBeUndefined();
    expect(chat?.canActivate).toBeUndefined();
  });

  it('should guard client and driver routes with auth and role guards', () => {
    expect(routes.find((route) => route.path === 'client/orders')?.canActivate).toEqual([
      authGuard,
      customerRoleGuard,
    ]);
    expect(routes.find((route) => route.path === 'client/orders/new')?.canActivate).toEqual([
      authGuard,
      customerRoleGuard,
    ]);
    expect(routes.find((route) => route.path === 'driver')?.canActivate).toEqual([
      authGuard,
      driverRoleGuard,
    ]);
    expect(routes.find((route) => route.path === '')?.canActivate).toBeUndefined();
    expect(routes.find((route) => route.path === 'login')?.canActivate).toBeUndefined();
    expect(routes.find((route) => route.path === '**')?.canActivate).toBeUndefined();
  });
});
