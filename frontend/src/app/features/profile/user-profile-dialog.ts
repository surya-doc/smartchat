import { DatePipe } from '@angular/common';
import { Component, Injector, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import {
  MAT_DIALOG_DATA,
  MatDialog,
  MatDialogModule,
  MatDialogRef,
} from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { Router } from '@angular/router';
import { UserSummary } from '../../core/api/models';
import { UsersApi } from '../../core/api/users-api';
import { AuthService } from '../../core/auth/auth.service';
import { problemMessage } from '../../core/http/problem-detail';
import { UserAvatar } from '../../shared/user-avatar';
import { PresenceStore } from '../presence/presence-store';

/**
 * Another user's profile card: photo, name, Premium badge, bio and a button to message them.
 * Open it with the page's injector so it can see who is online.
 */
export function openUserProfile(dialog: MatDialog, injector: Injector, userId: number): void {
  dialog.open(UserProfileDialog, { width: '360px', data: userId, injector, autoFocus: false });
}

@Component({
  selector: 'app-user-profile-dialog',
  imports: [
    DatePipe,
    MatButtonModule,
    MatDialogModule,
    MatIconModule,
    MatProgressSpinnerModule,
    UserAvatar,
  ],
  template: `
    @if (user(); as user) {
      <mat-dialog-content class="profile-card">
        <span class="avatar-wrap">
          <app-avatar class="big" [name]="user.username" [url]="user.avatarUrl" />
          @if (presence.isOnline(user.username)) {
            <span class="online-dot" title="Online"></span>
          }
        </span>
        <h2 class="name">
          {{ user.username }}
          @if (user.premium) {
            <mat-icon class="premium-badge" aria-label="Premium member">workspace_premium</mat-icon>
          }
        </h2>
        <p class="status">
          {{ presence.isOnline(user.username) ? 'Online' : 'Offline' }}
          @if (user.memberSince) {
            · Member since {{ user.memberSince | date: 'MMM yyyy' }}
          }
        </p>
        @if (user.bio) {
          <p class="bio">{{ user.bio }}</p>
        }
      </mat-dialog-content>
      <mat-dialog-actions align="end">
        <button matButton mat-dialog-close>Close</button>
        @if (!isMe(user)) {
          <button matButton="filled" (click)="message(user)">
            <mat-icon>chat</mat-icon> Message
          </button>
        }
      </mat-dialog-actions>
    } @else if (error(); as message) {
      <mat-dialog-content
        ><p class="error">{{ message }}</p></mat-dialog-content
      >
      <mat-dialog-actions align="end"
        ><button matButton mat-dialog-close>Close</button></mat-dialog-actions
      >
    } @else {
      <mat-dialog-content class="loading"
        ><mat-spinner diameter="32" aria-label="Loading profile"
      /></mat-dialog-content>
    }
  `,
  styles: `
    .profile-card {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 4px;
      padding-top: 24px;
      text-align: center;
    }
    .avatar-wrap {
      align-self: center;
    }
    .big {
      width: 96px;
      height: 96px;
      font-size: 32px;
    }
    .avatar-wrap .online-dot {
      right: 4px;
      bottom: 4px;
      width: 16px;
      height: 16px;
    }
    .name {
      display: flex;
      align-items: center;
      gap: 4px;
      margin: 12px 0 0;
      font: var(--mat-sys-title-large);
    }
    .premium-badge {
      color: #c9a227;
    }
    .status {
      margin: 0;
      font: var(--mat-sys-body-small);
      color: var(--mat-sys-on-surface-variant);
    }
    .bio {
      margin: 12px 0 0;
      white-space: pre-line;
      font: var(--mat-sys-body-medium);
    }
    .loading {
      display: grid;
      place-items: center;
      min-height: 160px;
    }
    .error {
      color: var(--mat-sys-error);
    }
  `,
})
export class UserProfileDialog {
  private readonly dialogRef = inject(MatDialogRef<UserProfileDialog>);
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  protected readonly presence = inject(PresenceStore);

  protected readonly user = signal<UserSummary | null>(null);
  protected readonly error = signal<string | null>(null);

  constructor() {
    inject(UsersApi)
      .get(inject<number>(MAT_DIALOG_DATA))
      .subscribe({
        next: (user) => this.user.set(user),
        error: (error: unknown) => this.error.set(problemMessage(error)),
      });
  }

  protected isMe(user: UserSummary): boolean {
    return user.username === this.auth.session()?.username;
  }

  protected message(user: UserSummary): void {
    this.dialogRef.close();
    void this.router.navigate(['/dm', user.id]);
  }
}
