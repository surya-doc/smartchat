import { Component, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { Router, RouterLink } from '@angular/router';
import { switchMap } from 'rxjs';
import { RoomsApi } from '../../core/api/rooms-api';
import { problemMessage } from '../../core/http/problem-detail';
import { Notifier } from '../../core/ui/notifier';
import { RoomStore } from './room-store';

/**
 * Opened from an invite link (/invite/:token). If the user isn't logged in, the auth guard
 * sends them to login first and brings them back here afterwards.
 */
@Component({
  selector: 'app-accept-invite',
  host: { class: 'page' },
  imports: [RouterLink, MatButtonModule, MatIconModule, MatProgressSpinnerModule],
  template: `
    @if (error(); as message) {
      <section class="empty-state">
        <span class="empty-icon" aria-hidden="true"><mat-icon>link_off</mat-icon></span>
        <h1>This invite didn't work</h1>
        <p>{{ message }}</p>
        <div class="empty-actions">
          <a matButton="filled" routerLink="/rooms">Back to rooms</a>
        </div>
      </section>
    } @else {
      <div class="center fill"><mat-spinner diameter="36" aria-label="Joining room" /></div>
    }
  `,
})
export class AcceptInvite {
  private readonly api = inject(RoomsApi);
  private readonly store = inject(RoomStore);
  private readonly router = inject(Router);
  private readonly notifier = inject(Notifier);

  readonly token = input.required<string>();
  protected readonly error = signal<string | null>(null);

  constructor() {
    toObservable(this.token)
      .pipe(
        switchMap((token) => this.api.acceptInvite(token)),
        takeUntilDestroyed(),
      )
      .subscribe({
        next: (room) => {
          this.store.add(room);
          this.notifier.success(`You joined ${room.name}`);
          void this.router.navigate(['/rooms', room.id], { replaceUrl: true });
        },
        error: (error: unknown) => this.error.set(problemMessage(error)),
      });
  }
}
