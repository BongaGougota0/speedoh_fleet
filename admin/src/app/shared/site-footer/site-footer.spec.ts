import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { SiteFooter } from './site-footer';

describe('SiteFooter', () => {
  let component: SiteFooter;
  let fixture: ComponentFixture<SiteFooter>;
  let root: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SiteFooter],
      providers: [provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(SiteFooter);
    component = fixture.componentInstance;
    fixture.detectChanges();
    await fixture.whenStable();
    root = fixture.nativeElement as HTMLElement;
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('renders South African contact details, brand and legal line', () => {
    const tel = root.querySelector<HTMLAnchorElement>('a[href="tel:+27115550123"]');
    expect(tel?.textContent).toContain('+27 11 555 0123');
    const mail = root.querySelector<HTMLAnchorElement>('a[href="mailto:hello@speedoh.co.za"]');
    expect(mail?.textContent).toContain('hello@speedoh.co.za');
    expect(root.querySelector('.brand')?.textContent).toContain('Speedoh Fleet');
    expect(root.querySelector('.legal')?.textContent).toContain('Licensed & Insured Across South Africa');
  });

  it('links Log in to /login and keeps placeholder links as #', () => {
    const links = Array.from(root.querySelectorAll<HTMLAnchorElement>('a'));
    const login = links.find((link) => link.textContent?.trim() === 'Log in');
    expect(login?.getAttribute('href')).toBe('/login');
    const placeholders = links.filter((link) => link.getAttribute('href') === '#');
    expect(placeholders.length).toBeGreaterThan(0);
    expect(placeholders.some((link) => link.getAttribute('aria-label') === 'Facebook')).toBe(true);
  });
});
