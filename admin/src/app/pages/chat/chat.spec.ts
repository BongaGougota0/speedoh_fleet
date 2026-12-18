import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { Chat } from './chat';

vi.mock('sweetalert2', () => {
  const store = globalThis as typeof globalThis & {
    __speedohSwalFireMock?: ReturnType<typeof vi.fn>;
  };
  const fire = (store.__speedohSwalFireMock ??= vi.fn().mockResolvedValue({
    isConfirmed: true,
  }));
  return { default: { fire } };
});

describe('Chat', () => {
  let fixture: ComponentFixture<Chat>;
  let root: HTMLElement;
  let httpMock: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;

  beforeEach(async () => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [Chat],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    httpMock = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(Chat);
    fixture.detectChanges();
    await fixture.whenStable();
    root = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    httpMock.verify();
  });

  const normalizedText = (element: Element | null | undefined): string =>
    (element?.textContent ?? '').replace(/\s+/g, ' ').trim();

  it('renders inside the dashboard shell with Orders active', () => {
    const details = Array.from(root.querySelectorAll<HTMLDetailsElement>('details'));
    expect(details).toHaveLength(2);
    expect(details[0].open).toBe(false);
    expect(details[1].open).toBe(true);
    const ordersLink = Array.from(root.querySelectorAll<HTMLAnchorElement>('.submenu a')).find(
      (link) => link.textContent?.trim() === 'Orders',
    );
    expect(ordersLink?.classList.contains('active')).toBe(true);
    expect(ordersLink?.getAttribute('aria-current')).toBe('page');
    expect(root.querySelector('.toolbar h2')?.textContent?.trim()).toBe('Chat');
  });

  it('renders static conversations with the first one selected', () => {
    const items = Array.from(root.querySelectorAll<HTMLButtonElement>('.conversation-item'));
    expect(items).toHaveLength(3);
    expect(items[0].classList.contains('active')).toBe(true);
    expect(items[0].getAttribute('aria-current')).toBe('true');
    expect(normalizedText(items[0])).toContain('Naledi Khumalo');
    expect(normalizedText(items[0])).toContain('09:42');
    expect(items[1].classList.contains('active')).toBe(false);
    expect(items[1].getAttribute('aria-current')).toBeNull();
    expect(normalizedText(items[1])).toContain('James Naidoo');
    expect(normalizedText(items[2])).toContain('Dispatch team');
  });

  it('renders the static thread header and incoming/outgoing message bubbles', () => {
    expect(normalizedText(root.querySelector('.thread-header'))).toContain('Naledi Khumalo');
    const messages = Array.from(root.querySelectorAll('.message'));
    expect(messages).toHaveLength(4);
    expect(root.querySelectorAll('.message.incoming')).toHaveLength(2);
    expect(root.querySelectorAll('.message.outgoing')).toHaveLength(2);
    expect(normalizedText(messages[0])).toContain('is my delivery still on schedule?');
    expect(normalizedText(messages[0])).toContain('09:30');
    expect(normalizedText(messages[1])).toContain('your driver is on the way');
    expect(normalizedText(messages[3])).toContain('09:40');
  });

  it('renders a disabled composer and send button and prevents form submission', () => {
    const input = root.querySelector<HTMLInputElement>('.composer input') as HTMLInputElement;
    const send = root.querySelector<HTMLButtonElement>('.composer button') as HTMLButtonElement;
    expect(input.disabled).toBe(true);
    expect(send.disabled).toBe(true);
    expect(send.getAttribute('aria-label')).toBe('Send message');

    const form = root.querySelector<HTMLFormElement>('.composer') as HTMLFormElement;
    const event = new Event('submit', { bubbles: true, cancelable: true });
    form.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);
  });

  it('makes no HTTP requests and does not navigate', () => {
    httpMock.expectNone(() => true);
    expect(navigate).not.toHaveBeenCalled();
  });
});
