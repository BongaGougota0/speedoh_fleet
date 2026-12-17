import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { routes } from './app.routes';
import { authGuard } from './core/auth/auth.guard';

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
    expect(routes.map((route) => route.path)).toEqual(['', 'login', 'orders', 'fleet', '**']);
    expect(routes.find((route) => route.path === '')?.title).toBe(
      'Speedoh Fleet | Moving Made Fast & Reliable',
    );
    expect(routes.find((route) => route.path === 'login')?.title).toBe('Log in | Speedoh Fleet');
    expect(routes.find((route) => route.path === 'orders')?.title).toBe('Orders | Speedoh Admin');
    expect(routes.find((route) => route.path === 'fleet')?.title).toBe('Vehicles | Speedoh Admin');
    expect(routes.find((route) => route.path === '**')?.redirectTo).toBe('');
  });

  it('should guard orders and fleet while leaving public routes open', () => {
    expect(routes.find((route) => route.path === 'orders')?.canActivate).toEqual([authGuard]);
    expect(routes.find((route) => route.path === 'fleet')?.canActivate).toEqual([authGuard]);
    expect(routes.find((route) => route.path === '')?.canActivate).toBeUndefined();
    expect(routes.find((route) => route.path === 'login')?.canActivate).toBeUndefined();
    expect(routes.find((route) => route.path === '**')?.canActivate).toBeUndefined();
  });
});
