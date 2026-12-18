import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';
import Swal from 'sweetalert2';
import { environment } from '../../../environments/environment';
import { AUTH_TOKEN_STORAGE_KEY, LoginResponse } from '../../core/auth/auth.models';
import { AuthService } from '../../core/auth/auth.service';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { Login } from './login';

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

function makeToken(roles: string[] = ['admin']): string {
  const nowSeconds = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
  const payload = base64UrlEncode(
    JSON.stringify({
      sub: '1',
      email: 'admin@speedoh.co.za',
      name: 'Nandi Mokoena',
      roles,
      exp: nowSeconds + 3600,
    }),
  );
  return `${header}.${payload}.signature`;
}

const LOGIN_URL = `${environment.apiBaseUrl}/api/auth/login`;

function loginResponse(
  overrides: Partial<LoginResponse> = {},
  roles: string[] = ['admin'],
): LoginResponse {
  return {
    token: makeToken(roles),
    tokenType: 'Bearer',
    expiresIn: 86400,
    expiresAt: new Date(Date.now() + 86400_000).toISOString(),
    user: {
      id: 1,
      name: 'Nandi Mokoena',
      email: 'admin@speedoh.co.za',
      roles,
    },
    ...overrides,
  };
}

describe('Login', () => {
  let fixture: ComponentFixture<Login>;
  let component: Login;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  let fire: typeof Swal.fire;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [Login],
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
    fixture = TestBed.createComponent(Login);
    component = fixture.componentInstance;
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  };

  const emailInput = (): HTMLInputElement =>
    root.querySelector<HTMLInputElement>('input[type="email"]') as HTMLInputElement;

  const passwordInput = (): HTMLInputElement =>
    root.querySelector<HTMLInputElement>('input[type="password"]') as HTMLInputElement;

  const rememberInput = (): HTMLInputElement =>
    root.querySelector<HTMLInputElement>('.auth-row input[type="checkbox"]') as HTMLInputElement;

  const submitButton = (): HTMLButtonElement =>
    root.querySelector<HTMLButtonElement>('button[type="submit"]') as HTMLButtonElement;

  const typeInto = (input: HTMLInputElement, value: string): void => {
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
  };

  const fillValid = (): void => {
    typeInto(emailInput(), 'admin@speedoh.co.za');
    typeInto(passwordInput(), 'Speedoh@123');
  };

  const submit = (): Event => {
    const event = new Event('submit', { bubbles: true, cancelable: true });
    root.querySelector('form')?.dispatchEvent(event);
    return event;
  };

  const errorTexts = (): string[] =>
    Array.from(root.querySelectorAll('.field-error')).map((element) =>
      (element.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );

  it('renders the preserved auth layout, branding, fields and placeholders', () => {
    create();

    expect(component).toBeTruthy();
    expect(root.classList.contains('auth-page')).toBe(true);
    expect(root.querySelector('app-site-header')).not.toBeNull();
    expect(root.querySelector('app-site-footer')).not.toBeNull();
    expect(root.querySelector('.header-actions .btn-primary')?.getAttribute('href')).toBe('/');
    expect(root.querySelectorAll('.nav .active')).toHaveLength(0);
    expect(root.querySelector('main.auth')).not.toBeNull();
    expect(root.querySelector('.card.auth-card')).not.toBeNull();
    expect(root.querySelector('h1')?.textContent?.trim()).toBe('Log in');
    expect(root.querySelector('.auth-lead')?.textContent).toContain(
      'Manage your orders and deliveries.',
    );

    const form = root.querySelector('form') as HTMLFormElement;
    expect(form.hasAttribute('novalidate')).toBe(true);
    expect(emailInput().required).toBe(true);
    expect(emailInput().getAttribute('autocomplete')).toBe('username');
    expect(passwordInput().required).toBe(true);
    expect(passwordInput().getAttribute('autocomplete')).toBe('current-password');
    expect(rememberInput().checked).toBe(false);
    expect(rememberInput().closest('label')?.textContent).toContain('Remember me');

    const forgot = root.querySelector<HTMLAnchorElement>('.auth-row a.link');
    expect(forgot?.getAttribute('href')).toBe('#');
    expect(forgot?.textContent).toContain('Forgot password?');
    expect(submitButton().textContent?.trim()).toBe('Log in');
  });

  it('marks fields touched, renders inline errors and sends no HTTP on invalid submit', () => {
    create();

    const event = submit();
    fixture.detectChanges();

    expect(event.defaultPrevented).toBe(true);
    expect(errorTexts()).toContain('Email is required.');
    expect(errorTexts()).toContain('Password is required.');
    expect(navigate).not.toHaveBeenCalled();
    expect(fire).not.toHaveBeenCalled();
    httpMock.expectNone(LOGIN_URL);

    typeInto(emailInput(), 'not-an-email');
    typeInto(passwordInput(), 'Speedoh@123');
    submit();
    fixture.detectChanges();

    expect(errorTexts()).toContain('Enter a valid email address.');
    expect(errorTexts()).not.toContain('Email is required.');
    httpMock.expectNone(LOGIN_URL);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('calls AuthService.login with the exact email, password, and remember values', () => {
    create();
    const auth = TestBed.inject(AuthService);
    const loginSpy = vi.spyOn(auth, 'login').mockReturnValue(of(loginResponse()));

    typeInto(emailInput(), 'admin@speedoh.co.za');
    typeInto(passwordInput(), 'Speedoh@123');
    rememberInput().checked = true;
    rememberInput().dispatchEvent(new Event('change', { bubbles: true }));

    submit();

    expect(loginSpy).toHaveBeenCalledTimes(1);
    expect(loginSpy).toHaveBeenCalledWith('admin@speedoh.co.za', 'Speedoh@123', true);
  });

  it('shows the welcome toast and navigates to /orders after a successful login', () => {
    create();
    fillValid();

    submit();
    const request = httpMock.expectOne(LOGIN_URL);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      email: 'admin@speedoh.co.za',
      password: 'Speedoh@123',
    });
    const response = loginResponse();
    request.flush(response);

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        position: 'top-end',
        icon: 'success',
        titleText: 'Welcome back, Nandi Mokoena!',
        showConfirmButton: false,
        timerProgressBar: true,
      }),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/orders']);
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBe(response.token);
  });

  it.each([
    [401, 'Invalid email or password'],
    [403, 'Admin access required'],
  ])('shows the ProblemDetail detail on %i login failure and stays on login', (status, detail) => {
    create();
    fillValid();

    submit();
    httpMock
      .expectOne(LOGIN_URL)
      .flush({ title: 'Error', status, detail }, { status, statusText: 'Error' });
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({ toast: true, icon: 'error', titleText: detail }),
    );
    expect(navigate).not.toHaveBeenCalled();
    expect(submitButton().disabled).toBe(false);
    expect(submitButton().textContent?.trim()).toBe('Log in');
    expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
  });

  it('shows the fallback error toast for 500 responses without a detail', () => {
    create();
    fillValid();

    submit();
    httpMock
      .expectOne(LOGIN_URL)
      .flush(
        { title: 'Internal Server Error', status: 500 },
        { status: 500, statusText: 'Internal Server Error' },
      );
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Unable to log in. Please try again.',
      }),
    );
    expect(navigate).not.toHaveBeenCalled();
    expect(submitButton().disabled).toBe(false);
  });

  it('shows the fallback error toast for network errors', () => {
    create();
    fillValid();

    submit();
    httpMock.expectOne(LOGIN_URL).error(new ProgressEvent('error'));
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        icon: 'error',
        titleText: 'Unable to log in. Please try again.',
      }),
    );
    expect(navigate).not.toHaveBeenCalled();
    expect(submitButton().disabled).toBe(false);
  });

  it('shows the login skeleton while the login request is pending and restores the form on failure', () => {
    create();
    fillValid();

    submit();
    fixture.detectChanges();

    const status = root.querySelector('.auth-card [role="status"]');
    expect(status?.getAttribute('aria-live')).toBe('polite');
    expect(status?.getAttribute('aria-busy')).toBe('true');
    expect(status?.textContent).toContain('Logging in…');
    expect(root.querySelector('.auth-card button[type="submit"]')).toBeNull();

    httpMock
      .expectOne(LOGIN_URL)
      .flush(
        { title: 'Internal Server Error', status: 500 },
        { status: 500, statusText: 'Internal Server Error' },
      );
    fixture.detectChanges();

    expect(submitButton().disabled).toBe(false);
    expect(submitButton().textContent?.trim()).toBe('Log in');
  });

  it.each([
    ['driver', ['driver']],
    ['customer', ['customer']],
    ['empty roles', []],
  ])(
    'rejects a successful %s login with Admin access required and clears the session',
    (_label, roles) => {
      create();
      fillValid();
      const auth = TestBed.inject(AuthService);

      submit();
      httpMock.expectOne(LOGIN_URL).flush(loginResponse({}, roles));
      fixture.detectChanges();

      expect(fire).toHaveBeenCalledTimes(1);
      expect(fire).toHaveBeenCalledWith(
        expect.objectContaining({
          toast: true,
          icon: 'error',
          titleText: 'Admin access required.',
        }),
      );
      expect(fire).not.toHaveBeenCalledWith(expect.objectContaining({ icon: 'success' }));
      expect(navigate).not.toHaveBeenCalled();
      expect(localStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
      expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
      expect(auth.token()).toBeNull();
      expect(auth.user()).toBeNull();
      expect(auth.isAuthenticated()).toBe(false);
      expect(submitButton().disabled).toBe(false);
      expect(submitButton().textContent?.trim()).toBe('Log in');
    },
  );

  it.each([
    ['uppercase admin', ['ADMIN']],
    ['mixed case admin', ['Admin']],
    ['mixed roles', ['driver', 'admin']],
  ])('accepts an %s login and navigates to /orders', (_label, roles) => {
    create();
    fillValid();

    submit();
    const response = loginResponse({}, roles);
    httpMock.expectOne(LOGIN_URL).flush(response);
    fixture.detectChanges();

    expect(fire).toHaveBeenCalledTimes(1);
    expect(fire).toHaveBeenCalledWith(
      expect.objectContaining({
        toast: true,
        icon: 'success',
        titleText: 'Welcome back, Nandi Mokoena!',
      }),
    );
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/orders']);
    expect(sessionStorage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBe(response.token);
  });

  it('redirects to /orders on creation when a valid admin token is already stored', () => {
    localStorage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken());

    create();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/orders']);
    httpMock.expectNone(LOGIN_URL);
  });

  it.each([
    ['localStorage', localStorage],
    ['sessionStorage', sessionStorage],
  ])('clears a stored non-admin %s session on creation without navigating', (_label, storage) => {
    storage.setItem(AUTH_TOKEN_STORAGE_KEY, makeToken(['driver']));

    create();

    const auth = TestBed.inject(AuthService);
    expect(navigate).not.toHaveBeenCalled();
    expect(storage.getItem(AUTH_TOKEN_STORAGE_KEY)).toBeNull();
    expect(auth.token()).toBeNull();
    expect(auth.user()).toBeNull();
    expect(fire).not.toHaveBeenCalled();
    httpMock.expectNone(LOGIN_URL);
  });
});
