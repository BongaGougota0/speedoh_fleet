import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { ImageSlider } from './image-slider';

describe('ImageSlider', () => {
  let fixture: ComponentFixture<ImageSlider>;
  let root: HTMLElement;

  const create = (images: string[] = [], label = 'Images'): void => {
    fixture = TestBed.createComponent(ImageSlider);
    fixture.componentRef.setInput('images', images);
    fixture.componentRef.setInput('label', label);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  };

  const image = (): HTMLImageElement => root.querySelector('.slider-frame img') as HTMLImageElement;
  const prev = (): HTMLButtonElement =>
    root.querySelector('button[aria-label="Previous image"]') as HTMLButtonElement;
  const next = (): HTMLButtonElement =>
    root.querySelector('button[aria-label="Next image"]') as HTMLButtonElement;
  const dots = (): HTMLButtonElement[] =>
    Array.from(root.querySelectorAll<HTMLButtonElement>('.slider-dot'));

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [ImageSlider] }).compileComponents();
  });

  it('renders real images with accessible alt text, controls and dots', () => {
    create(['assets/a.jpg', 'assets/b.jpg', 'assets/c.jpg'], 'Order images');

    expect(image().getAttribute('src')).toBe('assets/a.jpg');
    expect(image().alt).toBe('Order images image 1 of 3');
    expect(dots()).toHaveLength(3);
    expect(dots().map((dot) => dot.getAttribute('aria-label'))).toEqual([
      'Show image 1',
      'Show image 2',
      'Show image 3',
    ]);
    expect(dots()[0].classList.contains('active')).toBe(true);
    expect(dots()[0].getAttribute('aria-current')).toBe('true');
    expect(dots()[1].getAttribute('aria-current')).toBeNull();
  });

  it('navigates with next/prev wrapping around and jumps with dots', () => {
    create(['assets/a.jpg', 'assets/b.jpg', 'assets/c.jpg'], 'Vehicle images');

    next().click();
    fixture.detectChanges();
    expect(image().getAttribute('src')).toBe('assets/b.jpg');
    expect(image().alt).toBe('Vehicle images image 2 of 3');
    expect(dots()[1].classList.contains('active')).toBe(true);
    expect(dots()[1].getAttribute('aria-current')).toBe('true');

    next().click();
    next().click();
    fixture.detectChanges();
    expect(image().getAttribute('src')).toBe('assets/a.jpg');

    prev().click();
    fixture.detectChanges();
    expect(image().getAttribute('src')).toBe('assets/c.jpg');
    expect(image().alt).toBe('Vehicle images image 3 of 3');

    dots()[1].click();
    fixture.detectChanges();
    expect(image().getAttribute('src')).toBe('assets/b.jpg');
  });

  it('shows three placeholder slides when there are no images', () => {
    create([], 'Order images');

    expect(dots()).toHaveLength(3);
    expect(image().getAttribute('src')).toBe('assets/placeholder-1.svg');
    expect(image().alt).toBe('No image available');

    next().click();
    fixture.detectChanges();
    expect(image().getAttribute('src')).toBe('assets/placeholder-2.svg');
    expect(image().alt).toBe('No image available');

    prev().click();
    prev().click();
    fixture.detectChanges();
    expect(image().getAttribute('src')).toBe('assets/placeholder-3.svg');
  });

  it('resets to the first slide when the images input changes', () => {
    create(['assets/a.jpg', 'assets/b.jpg', 'assets/c.jpg'], 'Order images');
    next().click();
    next().click();
    fixture.detectChanges();
    expect(image().getAttribute('src')).toBe('assets/c.jpg');

    fixture.componentRef.setInput('images', ['assets/x.jpg', 'assets/y.jpg']);
    fixture.detectChanges();
    expect(image().getAttribute('src')).toBe('assets/x.jpg');
    expect(image().alt).toBe('Order images image 1 of 2');
    expect(dots()).toHaveLength(2);

    fixture.componentRef.setInput('images', []);
    fixture.detectChanges();
    expect(image().getAttribute('src')).toBe('assets/placeholder-1.svg');
    expect(image().alt).toBe('No image available');
    expect(dots()[0].classList.contains('active')).toBe(true);
  });

  it('does not autoplay images', () => {
    vi.useFakeTimers();
    try {
      create(['assets/a.jpg', 'assets/b.jpg'], 'Order images');
      vi.advanceTimersByTime(60_000);
      fixture.detectChanges();
      expect(image().getAttribute('src')).toBe('assets/a.jpg');
    } finally {
      vi.useRealTimers();
    }
  });
});
