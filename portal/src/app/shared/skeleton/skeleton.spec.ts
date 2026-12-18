import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Skeleton } from './skeleton';

describe('Skeleton', () => {
  let fixture: ComponentFixture<Skeleton>;
  let element: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [Skeleton] }).compileComponents();
  });

  it('renders an aria-hidden shimmer block with default dimensions', () => {
    fixture = TestBed.createComponent(Skeleton);
    element = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();

    expect(element.style.width).toBe('100%');
    expect(element.style.height).toBe('1em');
    expect(element.style.borderRadius).toBe('6px');
    const block = element.querySelector('.skeleton-block');
    expect(block?.getAttribute('aria-hidden')).toBe('true');
  });

  it('applies custom width, height and radius inputs', () => {
    fixture = TestBed.createComponent(Skeleton);
    element = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('width', '120px');
    fixture.componentRef.setInput('height', '20px');
    fixture.componentRef.setInput('radius', '4px');
    fixture.detectChanges();

    expect(element.style.width).toBe('120px');
    expect(element.style.height).toBe('20px');
    expect(element.style.borderRadius).toBe('4px');
  });
});
