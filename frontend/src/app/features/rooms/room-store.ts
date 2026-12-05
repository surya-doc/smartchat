import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { forkJoin } from 'rxjs';
import { RoomsApi } from '../../core/api/rooms-api';
import { Room, UnreadCounts, UnreadUpdate } from '../../core/api/models';
import { RealtimeService } from '../../core/realtime/realtime.service';

/**
 * The logged-in user's rooms and unread counts, shared by the sidebar and the pages.
 * Provided by the Shell, so it is created at login and thrown away at logout:
 * the next user never sees the previous user's rooms.
 *
 * Counts arrive live on /user/queue/unread. The room the user has open is kept at zero:
 * a new message there is read as soon as it appears, so the store tells the server right away.
 */
@Injectable()
export class RoomStore {
  private readonly api = inject(RoomsApi);
  private readonly realtime = inject(RealtimeService);

  private readonly _rooms = signal<Room[]>([]);
  private readonly _unread = signal<UnreadCounts>({});
  private readonly _loading = signal(true);
  private readonly _activeRoomId = signal<number | null>(null);
  private markReadTimer?: ReturnType<typeof setTimeout>;

  readonly rooms = computed(() =>
    [...this._rooms()].sort((a, b) =>
      a.name.localeCompare(b.name, undefined, { sensitivity: 'base' }),
    ),
  );
  readonly loading = this._loading.asReadonly();
  readonly roomIds = computed(() => new Set(this._rooms().map((room) => room.id)));

  constructor() {
    this.load();
    this.realtime
      .watch<UnreadUpdate>('/user/queue/unread')
      .pipe(takeUntilDestroyed())
      .subscribe((update) => this.applyUnread(update));
    // Updates sent while we were offline are lost: reload the real numbers.
    this.realtime.reconnected
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.load({ quiet: true }));
    inject(DestroyRef).onDestroy(() => clearTimeout(this.markReadTimer));
  }

  /** quiet: refresh in the background without the loading bar. */
  load(options: { quiet?: boolean } = {}): void {
    if (!options.quiet) {
      this._loading.set(true);
    }
    forkJoin({ rooms: this.api.myRooms(), unread: this.api.unreadCounts() }).subscribe({
      next: ({ rooms, unread }) => {
        this._rooms.set(rooms);
        this._unread.set(unread);
        this._loading.set(false);
        const active = this._activeRoomId();
        if (active !== null && (unread[active] ?? 0) > 0) {
          this.markRead(active);
        }
      },
      error: () => this._loading.set(false),
    });
  }

  unreadFor(roomId: number): number {
    // The room the user is looking at never shows a badge.
    return roomId === this._activeRoomId() ? 0 : (this._unread()[roomId] ?? 0);
  }

  /** A pushed count from the server. */
  applyUnread({ roomId, count }: UnreadUpdate): void {
    if (count > 0 && !this._loading() && !this.roomIds().has(roomId)) {
      // A room we don't list yet (joined in another tab, or just approved): refresh the list.
      this.load({ quiet: true });
      return;
    }
    if (count > 0 && roomId === this._activeRoomId()) {
      // The message is on screen, so it's read. Batch bursts into one request.
      this.scheduleMarkRead(roomId);
      return;
    }
    this._unread.update((counts) => ({ ...counts, [roomId]: count }));
  }

  /** Adds a room the user just created or joined (no-op if it's already listed). */
  add(room: Room): void {
    this._rooms.update((rooms) => (rooms.some((r) => r.id === room.id) ? rooms : [...rooms, room]));
  }

  /** Called when a room page opens (roomId) or closes (null). Both the old and the new room end up read. */
  setActiveRoom(roomId: number | null): void {
    const previous = this._activeRoomId();
    this._activeRoomId.set(roomId);
    if (previous !== null && previous !== roomId && (this._unread()[previous] ?? 0) > 0) {
      this.markRead(previous);
    }
    if (roomId !== null) {
      this.markRead(roomId);
    }
  }

  private scheduleMarkRead(roomId: number): void {
    clearTimeout(this.markReadTimer);
    this.markReadTimer = setTimeout(() => {
      if (this._activeRoomId() === roomId) {
        this.markRead(roomId);
      }
    }, 1000);
  }

  private markRead(roomId: number): void {
    this._unread.update((counts) => ({ ...counts, [roomId]: 0 }));
    this.api.markRead(roomId).subscribe({ error: () => undefined });
  }
}
