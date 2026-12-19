import { Component, DestroyRef, effect, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { AuthService } from './core/auth/auth.service';
import { PresenceStore } from './core/presence/presence.store';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
export class App {
  private readonly auth = inject(AuthService);
  private readonly presenceStore = inject(PresenceStore);
  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    effect(() => {
      if (this.auth.token() !== null && this.auth.isAdmin()) {
        this.presenceStore.start();
      } else {
        this.presenceStore.stop();
      }
    });
    this.destroyRef.onDestroy(() => this.presenceStore.stop());
  }
}
