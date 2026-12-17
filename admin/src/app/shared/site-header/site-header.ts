import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

interface NavLink {
  readonly label: string;
  readonly activeOnLanding?: boolean;
}

@Component({
  selector: 'app-site-header',
  imports: [RouterLink],
  templateUrl: './site-header.html',
  styleUrl: './site-header.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SiteHeader {
  readonly variant = input<'landing' | 'login'>('landing');
  protected readonly navLinks: readonly NavLink[] = [
    { label: 'About' },
    { label: 'Services' },
    { label: 'How It Works' },
    { label: 'Areas' },
    { label: 'Pricing' },
    { label: 'Testimonials' },
    { label: 'Quote', activeOnLanding: true },
    { label: 'Blog' },
    { label: 'Contact' },
  ];
}
