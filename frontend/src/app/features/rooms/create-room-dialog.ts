import { Component, inject, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { Room } from '../../core/api/models';
import { RoomsApi } from '../../core/api/rooms-api';
import { applyServerErrors } from '../../core/http/form-errors';

@Component({
  selector: 'app-create-room-dialog',
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressSpinnerModule,
    MatSlideToggleModule,
  ],
  templateUrl: './create-room-dialog.html',
})
export class CreateRoomDialog {
  private readonly api = inject(RoomsApi);
  private readonly dialogRef = inject<MatDialogRef<CreateRoomDialog, Room>>(MatDialogRef);

  // Mirrors CreateRoomRequest's validation on the backend.
  protected readonly form = inject(NonNullableFormBuilder).group({
    name: ['', [Validators.required, Validators.minLength(3), Validators.maxLength(100)]],
    description: ['', Validators.maxLength(500)],
    isPrivate: [false],
  });
  protected readonly submitting = signal(false);
  protected readonly serverError = signal<string | null>(null);

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitting.set(true);
    this.serverError.set(null);
    const { name, description, isPrivate } = this.form.getRawValue();
    this.api.create({ name: name.trim(), description: description.trim(), isPrivate }).subscribe({
      next: (room) => this.dialogRef.close(room),
      error: (error: unknown) => {
        this.submitting.set(false);
        this.serverError.set(applyServerErrors(this.form, error));
      },
    });
  }
}
