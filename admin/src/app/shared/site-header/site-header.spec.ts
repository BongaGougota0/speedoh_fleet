import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { SiteHeader } from './site-header';

describe('SiteHeader', () => {
  let component: SiteHeader;
  let fixture: ComponentFixture<SiteHeader>;
  let root: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SiteHeader],
      providers: [provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(SiteHeader);
    component = fixture.componentInstance;
    fixture.detectChanges();
    await fixture.whenStable();
    root = fixture.nativeElement as HTMLElement;
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('renders placeholder nav links and an active Quote on the landing variant', () => {
    const navLinks = Array.from(root.querySelectorAll<HTMLAnchorElement>('.nav a'));
    expect(navLinks).toHaveLength(9);
    expect(navLinks.every((link) => link.getAttribute('href') === '#')).toBe(true);
    const quote = navLinks.find((link) => link.textContent?.trim() === 'Quote');
    expect(quote?.classList.contains('active')).toBe(true);
    expect(navLinks.filter((link) => link.classList.contains('active'))).toHaveLength(1);
    expect(root.querySelector('.brand')?.textContent).toContain('Speedoh Fleet');
    expect(root.querySelector('.header-actions .btn-outline')?.getAttribute('href')).toBe('/login');
    expect(root.querySelector('.header-actions .btn-primary')?.getAttribute('href')).toBe('#');
  });

  it('renders router links to / and no active item on the login variant', async () => {
    fixture.componentRef.setInput('variant', 'login');
    fixture.detectChanges();
    await fixture.whenStable();

    const navLinks = Array.from(root.querySelectorAll<HTMLAnchorElement>('.nav a'));
    expect(navLinks).toHaveLength(9);
    expect(navLinks.every((link) => link.getAttribute('href') === '/')).toBe(true);
    expect(root.querySelectorAll('.nav .active')).toHaveLength(0);
    expect(root.querySelector('.header-actions .btn-outline')?.getAttribute('href')).toBe('/login');
    expect(root.querySelector('.header-actions .btn-primary')?.getAttribute('href')).toBe('/');
  });
});
