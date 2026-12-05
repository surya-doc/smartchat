import { FormGroup } from '@angular/forms';
import { fieldErrors, problemMessage } from './problem-detail';

/**
 * Puts the backend's validation messages onto the matching form controls (shown via
 * <mat-error>) and returns a message for anything that isn't tied to one field.
 */
export function applyServerErrors(form: FormGroup, error: unknown): string | null {
  const errors = fieldErrors(error);
  let placed = false;
  for (const [field, message] of Object.entries(errors)) {
    const control = form.get(field);
    if (control) {
      control.setErrors({ server: message });
      control.markAsTouched();
      placed = true;
    }
  }
  return placed ? null : problemMessage(error);
}
