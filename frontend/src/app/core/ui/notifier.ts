import { Injectable, inject } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';

/** Small wrapper around MatSnackBar so components don't repeat the same options. */
@Injectable({ providedIn: 'root' })
export class Notifier {
  private readonly snackBar = inject(MatSnackBar);

  success(message: string): void {
    this.snackBar.open(message, undefined, { duration: 3000 });
  }

  error(message: string): void {
    this.snackBar.open(message, 'Dismiss', { duration: 6000, panelClass: 'snack-error' });
  }

  /** A new notification, shown top-right (away from the message box), with an optional action. */
  info(message: string, action?: { label: string; run: () => void }): void {
    const ref = this.snackBar.open(message, action?.label, {
      duration: 5000,
      horizontalPosition: 'end',
      verticalPosition: 'top',
    });
    if (action) {
      ref.onAction().subscribe(() => action.run());
    }
  }
}
