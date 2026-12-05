import { Component, computed, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { Room } from '../../core/api/models';
import { RoomsApi } from '../../core/api/rooms-api';
import { Notifier } from '../../core/ui/notifier';

export interface BrowseRoomsData {
  memberRoomIds: Set<number>;
}

@Component({
  selector: 'app-browse-rooms-dialog',
  imports: [
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './browse-rooms-dialog.html',
})
export class BrowseRoomsDialog {
  private readonly api = inject(RoomsApi);
  private readonly notifier = inject(Notifier);
  private readonly dialogRef = inject<MatDialogRef<BrowseRoomsDialog, Room>>(MatDialogRef);
  private readonly data = inject<BrowseRoomsData>(MAT_DIALOG_DATA);

  /** null while loading. */
  protected readonly rooms = signal<Room[] | null>(null);
  protected readonly query = signal('');
  protected readonly joiningId = signal<number | null>(null);
  private readonly requestedIds = signal<ReadonlySet<number>>(new Set());

  protected readonly visibleRooms = computed(() => {
    const term = this.query().trim().toLowerCase();
    const rooms = this.rooms() ?? [];
    return term
      ? rooms.filter((room) =>
          `${room.name} ${room.description ?? ''}`.toLowerCase().includes(term),
        )
      : rooms;
  });

  constructor() {
    this.api.publicRooms().subscribe({
      next: (rooms) => this.rooms.set(rooms),
      error: () => this.rooms.set([]),
    });
  }

  protected isMember(room: Room): boolean {
    return this.data.memberRoomIds.has(room.id);
  }

  protected isRequested(room: Room): boolean {
    return this.requestedIds().has(room.id);
  }

  protected onSearch(event: Event): void {
    this.query.set((event.target as HTMLInputElement).value);
  }

  protected open(room: Room): void {
    this.dialogRef.close(room);
  }

  protected join(room: Room): void {
    this.joiningId.set(room.id);
    this.api.join(room.id).subscribe({
      next: (response) => {
        this.joiningId.set(null);
        if (response.status === 'JOINED' || response.status === 'ALREADY_MEMBER') {
          this.notifier.success(`You joined ${room.name}`);
          this.dialogRef.close(room);
        } else {
          // Private room: an admin has to approve the request first.
          this.requestedIds.update((ids) => new Set(ids).add(room.id));
          this.notifier.success(response.message);
        }
      },
      error: () => this.joiningId.set(null),
    });
  }
}
