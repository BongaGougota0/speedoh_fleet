import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';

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
  authService = inject(AuthService);
  readonly variant = input<'landing' | 'login'>('landing');
  protected readonly navLinks: readonly NavLink[] = [
    { label: 'About' },
    { label: 'Services' },
    { label: 'How It Works' },
    { label: 'Areas' },
    { label: 'Quote', activeOnLanding: true },
    { label: 'Blog' },
    { label: 'Contact' },
  ];

  logOut() {
    this.authService.logout();
  }
}
