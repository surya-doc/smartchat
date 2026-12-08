import { Component, Injector, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { Router } from '@angular/router';
import { catchError, debounceTime, distinctUntilChanged, map, of, switchMap } from 'rxjs';
import { UserSummary } from '../../core/api/models';
import { UsersApi } from '../../core/api/users-api';
import { avatarHue, initials } from '../../core/ui/avatar';
import { PresenceStore } from '../presence/presence-store';

/** Find someone by name to message. Closes with the chosen user. */
@Component({
  selector: 'app-new-dm-dialog',
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
  ],
  templateUrl: './new-dm-dialog.html',
})
export class NewDmDialog {
  private readonly dialogRef = inject<MatDialogRef<NewDmDialog, UserSummary>>(MatDialogRef);
  protected readonly presence = inject(PresenceStore);
  protected readonly query = new FormControl('', { nonNullable: true });
  /** null until the user types something. */
  protected readonly results = signal<UserSummary[] | null>(null);
  protected readonly initials = initials;
  protected readonly avatarHue = avatarHue;

  constructor() {
    const api = inject(UsersApi);
    this.query.valueChanges
      .pipe(
        map((value) => value.trim()),
        debounceTime(250),
        distinctUntilChanged(),
        switchMap((term) => (term ? api.search(term).pipe(catchError(() => of([]))) : of(null))),
        takeUntilDestroyed(),
      )
      .subscribe((results) => this.results.set(results));
  }

  protected choose(user: UserSummary): void {
    this.dialogRef.close(user);
  }
}

/**
 * Opens the dialog and goes to the conversation with whoever was picked. Pass an injector from
 * inside the shell, so the dialog can use the per-login stores (online status).
 */
export function startDirectMessage(dialog: MatDialog, injector: Injector, router: Router): void {
  dialog
    .open<NewDmDialog, void, UserSummary>(NewDmDialog, { width: '440px', injector })
    .afterClosed()
    .subscribe((user) => {
      if (user) {
        void router.navigate(['/dm', user.id]);
      }
    });
}
