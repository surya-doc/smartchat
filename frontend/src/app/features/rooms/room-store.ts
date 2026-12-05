import { Injectable, computed, inject, signal } from '@angular/core';
import { forkJoin } from 'rxjs';
import { RoomsApi } from '../../core/api/rooms-api';
import { Room, UnreadCounts } from '../../core/api/models';

/**
 * The logged-in user's rooms and unread counts, shared by the sidebar and the pages.
 * Provided by the Shell component, so it is created at login and thrown away at logout:
 * the next user never sees the previous user's rooms.
 */
@Injectable()
export class RoomStore {
  private readonly api = inject(RoomsApi);

  private readonly _rooms = signal<Room[]>([]);
  private readonly _unread = signal<UnreadCounts>({});
  private readonly _loading = signal(true);
  private readonly _activeRoomId = signal<number | null>(null);

  readonly rooms = computed(() =>
    [...this._rooms()].sort((a, b) =>
      a.name.localeCompare(b.name, undefined, { sensitivity: 'base' }),
    ),
  );
  readonly loading = this._loading.asReadonly();
  readonly roomIds = computed(() => new Set(this._rooms().map((room) => room.id)));

  load(): void {
    this._loading.set(true);
    forkJoin({ rooms: this.api.myRooms(), unread: this.api.unreadCounts() }).subscribe({
      next: ({ rooms, unread }) => {
        this._rooms.set(rooms);
        this._unread.set(unread);
        this._loading.set(false);
      },
      error: () => this._loading.set(false),
    });
  }

  unreadFor(roomId: number): number {
    // The room the user is looking at never shows a badge.
    return roomId === this._activeRoomId() ? 0 : (this._unread()[roomId] ?? 0);
  }

  /** Adds a room the user just created or joined (no-op if it's already listed). */
  add(room: Room): void {
    this._rooms.update((rooms) => (rooms.some((r) => r.id === room.id) ? rooms : [...rooms, room]));
  }

  /** Called when a room page opens or closes. Opening a room marks it read. */
  setActiveRoom(roomId: number | null): void {
    this._activeRoomId.set(roomId);
    if (roomId !== null) {
      this._unread.update((counts) => ({ ...counts, [roomId]: 0 }));
      this.api.markRead(roomId).subscribe();
    }
  }
}
