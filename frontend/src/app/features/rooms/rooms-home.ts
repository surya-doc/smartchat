import { Component, computed, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { AuthService } from '../../core/auth/auth.service';
import { RoomDialogs } from './room-dialogs';
import { RoomStore } from './room-store';

/** Shown at /rooms when no room is open. */
@Component({
  selector: 'app-rooms-home',
  host: { class: 'page' },
  imports: [MatButtonModule, MatIconModule],
  template: `
    <section class="empty-state">
      <span class="empty-icon" aria-hidden="true"><mat-icon>forum</mat-icon></span>
      <h1>Hi {{ username() }} 👋</h1>
      @if (!store.loading() && store.rooms().length === 0) {
        <p>You're not in any rooms yet. Start one, or find a public room to join.</p>
      } @else {
        <p>Pick a room on the left, or start something new.</p>
      }
      <div class="empty-actions">
        <button matButton="filled" (click)="dialogs.createRoom()">
          <mat-icon>add_comment</mat-icon> Create a room
        </button>
        <button matButton="outlined" (click)="dialogs.browseRooms()">
          <mat-icon>travel_explore</mat-icon> Browse public rooms
        </button>
      </div>
    </section>
  `,
})
export class RoomsHome {
  protected readonly store = inject(RoomStore);
  protected readonly dialogs = inject(RoomDialogs);
  private readonly auth = inject(AuthService);
  protected readonly username = computed(() => this.auth.session()?.username ?? '');
}
