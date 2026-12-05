import { Injectable, inject } from '@angular/core';
import { MatDialog } from '@angular/material/dialog';
import { Router } from '@angular/router';
import { Room } from '../../core/api/models';
import { BrowseRoomsData, BrowseRoomsDialog } from './browse-rooms-dialog';
import { CreateRoomDialog } from './create-room-dialog';
import { RoomStore } from './room-store';

/**
 * Opens the "create" and "browse" dialogs and handles what happens after them
 * (add the room to the sidebar, open it), so the sidebar and the home page share one flow.
 */
@Injectable()
export class RoomDialogs {
  private readonly dialog = inject(MatDialog);
  private readonly store = inject(RoomStore);
  private readonly router = inject(Router);

  createRoom(): void {
    this.dialog
      .open<CreateRoomDialog, void, Room>(CreateRoomDialog, { width: '480px' })
      .afterClosed()
      .subscribe((room) => this.openRoom(room));
  }

  browseRooms(): void {
    this.dialog
      .open<BrowseRoomsDialog, BrowseRoomsData, Room>(BrowseRoomsDialog, {
        width: '560px',
        data: { memberRoomIds: this.store.roomIds() },
      })
      .afterClosed()
      .subscribe((room) => this.openRoom(room));
  }

  private openRoom(room: Room | undefined): void {
    if (room) {
      this.store.add(room);
      void this.router.navigate(['/rooms', room.id]);
    }
  }
}
