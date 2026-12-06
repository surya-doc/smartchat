import { Component, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { JoinRequest, Room } from '../../core/api/models';
import { RoomsApi } from '../../core/api/rooms-api';
import { avatarHue, initials } from '../../core/ui/avatar';
import { Notifier } from '../../core/ui/notifier';
import { timeAgo } from '../../core/ui/time';

/** Admins approve or decline people asking to join a private room. */
@Component({
  selector: 'app-join-requests-dialog',
  imports: [MatButtonModule, MatDialogModule, MatIconModule, MatProgressSpinnerModule],
  templateUrl: './join-requests-dialog.html',
})
export class JoinRequestsDialog {
  private readonly api = inject(RoomsApi);
  private readonly notifier = inject(Notifier);
  protected readonly room = inject<Room>(MAT_DIALOG_DATA);

  protected readonly requests = signal<JoinRequest[] | null>(null);
  protected readonly busyId = signal<number | null>(null);
  protected readonly initials = initials;
  protected readonly avatarHue = avatarHue;
  protected readonly timeAgo = timeAgo;

  constructor() {
    this.api.joinRequests(this.room.id).subscribe({
      next: (requests) => this.requests.set(requests),
      error: () => this.requests.set([]),
    });
  }

  protected decide(request: JoinRequest, approve: boolean): void {
    this.busyId.set(request.id);
    const call = approve
      ? this.api.approveRequest(this.room.id, request.id)
      : this.api.rejectRequest(this.room.id, request.id);
    call.subscribe({
      next: () => {
        this.busyId.set(null);
        this.requests.update((requests) => (requests ?? []).filter((r) => r.id !== request.id));
        this.notifier.success(
          approve ? `${request.username} can now join` : `Declined ${request.username}`,
        );
      },
      error: () => this.busyId.set(null),
    });
  }
}
