import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Landing } from './landing';

describe('Landing', () => {
  let component: Landing;
  let fixture: ComponentFixture<Landing>;
  let root: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Landing],
      providers: [provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(Landing);
    component = fixture.componentInstance;
    fixture.detectChanges();
    await fixture.whenStable();
    root = fixture.nativeElement as HTMLElement;
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('renders the hero image, SA phone link, stats, header and footer', () => {
    expect(root.querySelector('img')?.getAttribute('src')).toBe('assets/hero.jpg');
    expect(root.querySelector('a[href="tel:+27115550123"]')?.textContent).toContain(
      'Call +27 11 555 0123',
    );
    expect(root.querySelectorAll('.stat')).toHaveLength(8);
    expect(root.textContent).toContain('Moves Completed');
    expect(root.textContent).toContain('Successful Moves');
    expect(root.querySelector('.badge')?.textContent).toContain(
      'Licensed & Insured Across South Africa',
    );
    expect(root.querySelector('app-site-header')).not.toBeNull();
    expect(root.querySelector('app-site-footer')).not.toBeNull();
  });
});
