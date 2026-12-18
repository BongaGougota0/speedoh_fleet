import { ChangeDetectionStrategy, Component, computed, input, linkedSignal } from '@angular/core';

const PLACEHOLDER_SLIDES = [
  'assets/placeholder-1.svg',
  'assets/placeholder-2.svg',
  'assets/placeholder-3.svg',
];

interface SliderDot {
  index: number;
  label: string;
}

@Component({
  selector: 'app-image-slider',
  templateUrl: './image-slider.html',
  styleUrl: './image-slider.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ImageSlider {
  readonly images = input<string[]>([]);
  readonly label = input<string>('Images');

  private readonly imagesKey = computed(() => this.images().join('\u0000'));
  protected readonly index = linkedSignal<string, number>({
    source: this.imagesKey,
    computation: () => 0,
  });
  protected readonly isPlaceholder = computed(() => this.images().length === 0);
  protected readonly slides = computed(() =>
    this.isPlaceholder() ? PLACEHOLDER_SLIDES : this.images(),
  );
  protected readonly safeIndex = computed(() =>
    Math.max(0, Math.min(this.index(), this.slides().length - 1)),
  );
  protected readonly current = computed(() => this.slides()[this.safeIndex()] ?? this.slides()[0]);
  protected readonly dots = computed<SliderDot[]>(() =>
    this.slides().map((_, index) => ({
      index,
      label: `Show image ${index + 1}`,
    })),
  );
  protected readonly altText = computed(() => {
    if (this.isPlaceholder()) return 'No image available';
    return `${this.label()} image ${this.safeIndex() + 1} of ${this.slides().length}`;
  });

  protected prev(): void {
    const count = this.slides().length;
    if (count === 0) return;
    this.index.set((this.safeIndex() - 1 + count) % count);
  }

  protected next(): void {
    const count = this.slides().length;
    if (count === 0) return;
    this.index.set((this.safeIndex() + 1) % count);
  }

  protected goTo(index: number): void {
    if (index < 0 || index >= this.slides().length) return;
    this.index.set(index);
  }
}
